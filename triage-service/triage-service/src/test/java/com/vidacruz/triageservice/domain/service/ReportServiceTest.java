package com.vidacruz.triageservice.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.vidacruz.triageservice.domain.dto.LatencyPercentileReport;
import com.vidacruz.triageservice.domain.dto.OperationHourReport;
import com.vidacruz.triageservice.domain.dto.SlaOperationalReport;
import com.vidacruz.triageservice.domain.exception.InvalidReportRequestException;
import com.vidacruz.triageservice.domain.port.ReportQueryRepository;
import com.vidacruz.triageservice.domain.report.ReportPolicy;

import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

/** B-2: the legacy {@code /triage/reports/*} routes apply the same range rules as {@code /triage/reportes/operacion}. */
@DisplayName("ReportService: legacy report range rules (B-2)")
class ReportServiceTest {

	private static final String FROM = "2026-03-01";
	private static final String TO = "2026-03-31";

	private final AtomicReference<Instant[]> received = new AtomicReference<>();

	private final ReportQueryRepository repository = new ReportQueryRepository() {
		@Override
		public Flux<OperationHourReport> operationByHour(Instant from, Instant to) {
			return record(from, to);
		}

		@Override
		public Flux<LatencyPercentileReport> latencyByLevel(Instant from, Instant to) {
			return record(from, to);
		}

		@Override
		public Flux<SlaOperationalReport> slaOperational(Instant from, Instant to) {
			return record(from, to);
		}

		private <T> Flux<T> record(Instant from, Instant to) {
			received.set(new Instant[] { from, to });
			return Flux.empty();
		}
	};

	private final ReportService service = new ReportService(repository, new ReportPolicy(Duration.ofDays(31)));

	@Test
	@DisplayName("a missing 'from' is rejected before any query runs")
	void missingFromIsRejected() {
		StepVerifier.create(service.operationByHour(null, TO))
				.expectErrorSatisfies(error -> assertThat(error)
						.isInstanceOfSatisfying(InvalidReportRequestException.class, ex -> {
							assertThat(ex.field()).isEqualTo("from");
							assertThat(ex.code()).isEqualTo(InvalidReportRequestException.VALIDATION_CODE);
						}))
				.verify();
		assertThat(received.get()).isNull();
	}

	@Test
	@DisplayName("a missing 'to' is rejected for every legacy report")
	void missingToIsRejected() {
		StepVerifier.create(service.percentileLatencyByLevel(FROM, " "))
				.expectErrorSatisfies(error -> assertThat(error)
						.isInstanceOfSatisfying(InvalidReportRequestException.class,
								ex -> assertThat(ex.field()).isEqualTo("to")))
				.verify();
		assertThat(received.get()).isNull();
	}

	@Test
	@DisplayName("a range longer than the policy maximum is rejected with INVALID_REPORT_RANGE")
	void rangeAboveMaximumIsRejected() {
		StepVerifier.create(service.operationalSla("2026-01-01", "2026-02-01"))
				.expectErrorSatisfies(error -> assertThat(error)
						.isInstanceOfSatisfying(InvalidReportRequestException.class, ex -> {
							assertThat(ex.code()).isEqualTo(InvalidReportRequestException.RANGE_CODE);
							assertThat(ex.field()).isEqualTo("hasta");
						}))
				.verify();
		assertThat(received.get()).isNull();
	}

	@Test
	@DisplayName("a valid range reaches the repository with inclusive UTC bounds")
	void validRangeIsForwardedWithInclusiveBounds() {
		StepVerifier.create(service.operationByHour(FROM, TO)).verifyComplete();

		assertThat(received.get()[0]).isEqualTo(Instant.parse("2026-03-01T00:00:00Z"));
		assertThat(received.get()[1]).isEqualTo(Instant.parse("2026-03-31T23:59:59.999999999Z"));
	}
}
