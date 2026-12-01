plugins {
	java
	id("org.springframework.boot") version "3.5.16"
	id("io.spring.dependency-management") version "1.1.7"
}

group = "com.vidacruz"
version = "0.0.1-SNAPSHOT"

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(21)
	}
}

repositories {
	mavenCentral()
}

extra["springAiVersion"] = "1.1.8"
extra["springCloudVersion"] = "2025.0.3"
// Managed-version overrides for HIGH/CRITICAL CVE remediation (ADR-11 scanner evidence).
extra["jackson-bom.version"] = "2.21.7"
extra["netty.version"] = "4.1.137.Final"
extra["postgresql.version"] = "42.7.12"

dependencies {
	implementation("org.springframework.boot:spring-boot-starter-actuator")
	// Micrometer Observation to OpenTelemetry bridge; OTLP export is enabled only where the endpoint is configured.
	implementation("io.micrometer:micrometer-tracing-bridge-otel")
	implementation("io.opentelemetry:opentelemetry-exporter-otlp")
	implementation("org.springframework.boot:spring-boot-starter-data-r2dbc")
	implementation("org.springframework.boot:spring-boot-starter-jdbc")
	implementation("org.springframework.boot:spring-boot-starter-data-redis-reactive")
	implementation("org.springframework.kafka:spring-kafka")
	implementation("io.projectreactor.kafka:reactor-kafka")
	implementation("org.springframework.boot:spring-boot-starter-security")
	implementation("org.springframework.boot:spring-boot-starter-webflux")
	// springdoc 2.x targets Spring Boot 3.x and serves /v3/api-docs plus the Swagger UI behind the public /docs routes.
	implementation("org.springdoc:springdoc-openapi-starter-webflux-ui:2.10.1")
	// RAG retrieval runs on Spring AI's VectorStore and EmbeddingModel abstractions; the store implementation is our own
	// (SpringAiPgvectorStore over VectorRepository), so only the vector-store API is needed, not the pgvector starter.
	implementation("org.springframework.ai:spring-ai-vector-store")
	// ADR-05 experiment: all three C17 chat nodes run on Spring AI ChatClient. The ollama starter supplies its
	// ChatModel; the other two providers are built explicitly from custom properties (no second autoconfiguration).
	implementation("org.springframework.ai:spring-ai-starter-model-ollama")
	implementation("org.springframework.ai:spring-ai-google-genai")
	implementation("org.springframework.ai:spring-ai-openai")
	implementation("org.springframework.cloud:spring-cloud-starter-circuitbreaker-reactor-resilience4j")
	implementation("org.flywaydb:flyway-core")
	implementation("org.flywaydb:flyway-database-postgresql")
	developmentOnly("org.springframework.boot:spring-boot-devtools")
	runtimeOnly("io.micrometer:micrometer-registry-prometheus")
	runtimeOnly("org.postgresql:postgresql")
	runtimeOnly("org.postgresql:r2dbc-postgresql")
	testImplementation("org.springframework.boot:spring-boot-starter-test")
	testImplementation("com.tngtech.archunit:archunit:1.4.1")
	testImplementation("io.projectreactor:reactor-test")
	testImplementation("org.springframework.boot:spring-boot-testcontainers")
	testImplementation("org.testcontainers:junit-jupiter")
	testImplementation("org.testcontainers:kafka")
	testImplementation("org.testcontainers:postgresql")
	testImplementation("org.testcontainers:r2dbc")
	// TST-RXN: BlockHound detects blocking calls on reactor threads (ADR-04/ADR-05).
	testImplementation("io.projectreactor.tools:blockhound:1.0.10.RELEASE")
	testImplementation("io.projectreactor.tools:blockhound-junit-platform:1.0.10.RELEASE")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

dependencyManagement {
	imports {
		mavenBom("org.springframework.ai:spring-ai-bom:${property("springAiVersion")}")
		mavenBom("org.springframework.cloud:spring-cloud-dependencies:${property("springCloudVersion")}")
	}
	dependencies {
		dependency("com.google.guava:guava:33.7.2-jre")
		dependency("org.bouncycastle:bcprov-jdk18on:1.85")
		dependency("org.xerial.snappy:snappy-java:1.1.10.9")
		dependency("at.yawk.lz4:lz4-java:1.11.4")
		// Spring AI 1.1.8 pulls MCP SDK 0.18.3; the CVE fix starts at 1.0.0.
		dependency("io.modelcontextprotocol.sdk:mcp-core:1.0.0")
		dependency("io.modelcontextprotocol.sdk:mcp-json-jackson2:1.0.0")
	}
}

// ADR-04 load evidence (@Tag("load")) is excluded from `test`/`build` and runs only with `./gradlew loadTest`.
tasks.register<Test>("loadTest") {
	description = "Runs the @Tag(\"load\") pgvector retrieval load tests (ADR-04). Needs Docker."
	group = "verification"
	testClassesDirs = sourceSets["test"].output.classesDirs
	classpath = sourceSets["test"].runtimeClasspath
	outputs.upToDateWhen { false }
}

tasks.withType<Test> {
	val loadOnly = name == "loadTest"
	useJUnitPlatform {
		if (loadOnly) includeTags("load") else excludeTags("load")
	}
	// BlockHound instruments JDK classes by adding methods (JDK 13+).
	jvmArgs("-XX:+AllowRedefinitionToAddDeleteMethods")
	// Keep CI's Linux entropy source non-blocking (/dev/urandom); Windows uses its native provider.
	if (!System.getProperty("os.name").lowercase().contains("win")) {
		systemProperty("java.security.egd", "file:/dev/./urandom")
	}
}
