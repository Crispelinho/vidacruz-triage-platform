package com.vidacruz.clinicalassistantservice.config;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.boot.autoconfigure.jdbc.JdbcConnectionDetails;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Boot skips JDBC DataSource auto-configuration when an R2DBC ConnectionFactory is present.
 * PGVectorStore (Spring AI) needs JDBC, so the DataSource is declared explicitly here.
 */
@Configuration(proxyBeanMethods = false)
class JdbcConfiguration {

	@Bean
	@ConfigurationProperties("spring.datasource")
	DataSourceProperties dataSourceProperties() {
		return new DataSourceProperties();
	}

	@Bean
	DataSource dataSource(DataSourceProperties properties, ObjectProvider<JdbcConnectionDetails> connectionDetails) {
		// Test containers expose their coordinates through JdbcConnectionDetails; production uses spring.datasource.*
		JdbcConnectionDetails details = connectionDetails.getIfAvailable(() -> fromProperties(properties));
		// Hikari's default of 10 per pod doubles the connections the shared PostgreSQL can give. The blocking pgvector
		// calls run on at most RAG thread-cap (4) threads, so 5 leaves one connection for Flyway and bursts.
		HikariDataSource dataSource = DataSourceBuilder.create()
				.type(HikariDataSource.class)
				.url(details.getJdbcUrl())
				.username(details.getUsername())
				.password(details.getPassword())
				.build();
		dataSource.setMaximumPoolSize(5);
		return dataSource;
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
