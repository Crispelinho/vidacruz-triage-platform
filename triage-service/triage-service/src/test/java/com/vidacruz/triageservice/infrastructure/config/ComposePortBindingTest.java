package com.vidacruz.triageservice.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * B-1: every host port published by docker-compose.yml goes through BIND_ADDRESS, whose default is loopback. The file
 * is read from the repository root (two levels above this module).
 */
@DisplayName("docker-compose.yml: published ports bind to BIND_ADDRESS (B-1)")
class ComposePortBindingTest {

	private static final Path COMPOSE = Path.of("../../docker-compose.yml");
	private static final String EXPECTED_PREFIX = "- \"${BIND_ADDRESS:-127.0.0.1}:";
	private static final int PUBLISHED_PORTS = 10;

	@Test
	@DisplayName("every quoted port mapping starts with ${BIND_ADDRESS:-127.0.0.1}")
	void everyPublishedPortUsesBindAddress() throws IOException {
		assertThat(COMPOSE.toFile()).as("docker-compose.yml must exist at %s", COMPOSE.toAbsolutePath()).exists();

		List<String> quotedEntries = Files.readAllLines(COMPOSE).stream()
				.map(String::strip)
				.filter(line -> line.startsWith("- \""))
				.toList();

		assertThat(quotedEntries).hasSize(PUBLISHED_PORTS);
		assertThat(quotedEntries).allSatisfy(entry -> assertThat(entry).startsWith(EXPECTED_PREFIX));
	}
}
