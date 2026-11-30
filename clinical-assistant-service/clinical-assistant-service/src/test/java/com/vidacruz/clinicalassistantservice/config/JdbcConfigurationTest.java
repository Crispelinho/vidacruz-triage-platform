package com.vidacruz.clinicalassistantservice.config;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * The JDBC pool follows {@code clinical.vector-store.scheduler.thread-cap} (ADR-04, F-4 of the pgvector load audit), so
 * changing the thread cap alone cannot leave scheduler threads waiting for a connection. No connection is opened:
 * Hikari connects lazily.
 */
class JdbcConfigurationTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withUserConfiguration(JdbcConfiguration.class)
			.withPropertyValues("spring.datasource.url=jdbc:postgresql://localhost:1/unused",
					"spring.datasource.username=unused", "spring.datasource.password=unused");

	@Test
	void defaultPoolIsTheDefaultThreadCapPlusOneReserveConnection() {
		runner.run(context -> {
			assertThat(context).hasNotFailed();
			assertThat(maximumPoolSize(context.getBean(DataSource.class))).isEqualTo(5);
		});
	}

	@Test
	void poolFollowsAConfiguredThreadCap() {
		runner.withPropertyValues("clinical.vector-store.scheduler.thread-cap=8").run(context -> {
			assertThat(context).hasNotFailed();
			assertThat(maximumPoolSize(context.getBean(DataSource.class)))
				.isEqualTo(8 + JdbcConfiguration.RESERVE_CONNECTIONS);
		});
	}

	private static int maximumPoolSize(DataSource dataSource) {
		assertThat(dataSource).isInstanceOf(HikariDataSource.class);
		return ((HikariDataSource) dataSource).getMaximumPoolSize();
	}

}
