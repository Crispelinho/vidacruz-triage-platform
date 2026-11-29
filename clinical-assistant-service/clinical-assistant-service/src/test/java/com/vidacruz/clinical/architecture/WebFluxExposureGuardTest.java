package com.vidacruz.clinical.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * Guards the two WebFlux code paths that the accepted CVE-2026-47890 and CVE-2026-47892 residual risk depends on.
 * The acceptance record is docs/audits/20261128/cve-remediation.md; introducing either path invalidates it.
 */
class WebFluxExposureGuardTest {

	private static JavaClasses production;

	@BeforeAll
	static void importProductionClasses() {
		production = new ClassFileImporter()
				.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("com.vidacruz.clinical", "com.vidacruz.clinicalassistantservice");
	}

	@Test
	void noFunctionalEndpoints() {
		noClasses()
				.should().dependOnClassesThat()
				.resideInAnyPackage("org.springframework.web.reactive.function.server..")
				.because("CVE-2026-47892 needs functional endpoints; authorization stays in WebFilterChain filters")
				.check(production);
	}

	@Test
	void noViewFragmentRendering() {
		noClasses()
				.should().dependOnClassesThat()
				.resideInAnyPackage("org.springframework.web.reactive.result.view..")
				.because("CVE-2026-47890 needs view fragments; responses are JSON or ServerSentEvent bodies")
				.check(production);
	}
}
