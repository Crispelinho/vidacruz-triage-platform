package com.vidacruz.clinicalassistantservice.config;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.boot.autoconfigure.jdbc.JdbcConnectionDetails;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.vidacruz.clinical.infrastructure.config.VectorStoreProperties;

/**
 * Boot skips JDBC DataSource auto-configuration when an R2DBC ConnectionFactory is present.
 * PGVectorStore (Spring AI) needs JDBC, so the DataSource is declared explicitly here.
 *
 * <p>The pool size is derived from {@code clinical.vector-store.scheduler.thread-cap} (ADR-04). Every blocking JDBC
 * call runs on that bounded scheduler, so the pool needs one connection per thread plus a reserve. Deriving the size
 * keeps the two values from drifting apart when only one of them is changed.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(VectorStoreProperties.class)
class JdbcConfiguration {

	/** Connections above the scheduler thread cap, for Flyway at startup and short bursts. */
	static final int RESERVE_CONNECTIONS = 1;

	@Bean
	@ConfigurationProperties("spring.datasource")
	DataSourceProperties dataSourceProperties() {
		return new DataSourceProperties();
	}

	@Bean
	DataSource dataSource(DataSourceProperties properties, ObjectProvider<JdbcConnectionDetails> connectionDetails,
			VectorStoreProperties vectorStore) {
		// Test containers expose their coordinates through JdbcConnectionDetails; production uses spring.datasource.*
		JdbcConnectionDetails details = connectionDetails.getIfAvailable(() -> fromProperties(properties));
		// Hikari's default of 10 per pod doubles the connections the shared PostgreSQL can give. The blocking pgvector
		// calls run on at most thread-cap threads, so the pool is thread-cap + 1 (5 with the default of 4).
		HikariDataSource dataSource = DataSourceBuilder.create()
				.type(HikariDataSource.class)
				.url(details.getJdbcUrl())
				.username(details.getUsername())
				.password(details.getPassword())
				.build();
		dataSource.setMaximumPoolSize(poolSize(vectorStore.scheduler()));
		return dataSource;
	}

	static int poolSize(VectorStoreProperties.Scheduler scheduler) {
		return scheduler.threadCap() + RESERVE_CONNECTIONS;
	}

	private static JdbcConnectionDetails fromProperties(DataSourceProperties properties) {
		return new JdbcConnectionDetails() {
			@Override
			public String getJdbcUrl() {
				return properties.getUrl();
			}

			@Override
			public String getUsername() {
				return properties.getUsername();
			}

			@Override
			public String getPassword() {
				return properties.getPassword();
			}
		};
	}

}
