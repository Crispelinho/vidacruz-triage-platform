package com.vidacruz.triageservice.domain.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

import com.vidacruz.triageservice.domain.dto.LatencyPercentileReport;
import com.vidacruz.triageservice.domain.dto.OperationHourReport;
import com.vidacruz.triageservice.domain.dto.SlaOperationalReport;
import com.vidacruz.triageservice.domain.exception.InvalidReportRequestException;
import com.vidacruz.triageservice.domain.port.ReportQueryRepository;
import com.vidacruz.triageservice.domain.report.ReportPeriod;
import com.vidacruz.triageservice.domain.report.ReportPolicy;

import reactor.core.publisher.Flux;

/**
 * RF-05 reports. Date parsing and the inclusive range contract stay in the domain; SQL lives behind
 * {@link ReportQueryRepository}. All time bucketing is done in UTC.
 */
public class ReportService {

	private final ReportQueryRepository reports;
	private final ReportPolicy policy;

	public ReportService(ReportQueryRepository reports, ReportPolicy policy) {
		this.reports = reports;
		this.policy = policy;
	}

	/** B-2: the legacy routes need a bounded range, checked with the same policy as {@code /triage/reportes/operacion}. */
	public Flux<OperationHourReport> operationByHour(String from, String to) {
		return Flux.defer(() -> {
			ReportPeriod period = bounded(from, to);
			return reports.operationByHour(period.from(), period.to());
		});
	}

	public Flux<LatencyPercentileReport> percentileLatencyByLevel(String from, String to) {
		return Flux.defer(() -> {
			ReportPeriod period = bounded(from, to);
			return reports.latencyByLevel(period.from(), period.to());
		});
	}

	public Flux<SlaOperationalReport> operationalSla(String from, String to) {
		return Flux.defer(() -> {
			ReportPeriod period = bounded(from, to);
			return reports.slaOperational(period.from(), period.to());
		});
	}

	private ReportPeriod bounded(String from, String to) {
		Instant desde = parseInstant(from, false);
		if (desde == null) {
			throw InvalidReportRequestException.missing("from");
		}
		Instant hasta = parseInstant(to, true);
		if (hasta == null) {
			throw InvalidReportRequestException.missing("to");
		}
		return policy.periodBetween(desde, hasta);
	}

	private static Instant parseInstant(String value, boolean upperBound) {
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			return Instant.parse(value);
		} catch (DateTimeParseException ignored) {
			// try offset datetime
		}
		try {
			return OffsetDateTime.parse(value).toInstant();
		} catch (DateTimeParseException ignored) {
			// try local date
		}
		try {
			LocalDate date = LocalDate.parse(value);
			return upperBound
					? date.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).minusNanos(1)
					: date.atStartOfDay().toInstant(ZoneOffset.UTC);
		} catch (DateTimeParseException ex) {
			throw new IllegalArgumentException("Invalid date parameter: " + value, ex);
		}
	}
}
