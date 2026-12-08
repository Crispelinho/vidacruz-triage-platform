package com.vidacruz.clinical.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * Dependencies point inward: the application layer reaches the domain, never an adapter. Ports that the domain owns
 * (repositories and metrics) live in {@code domain.ports} so the rule above can see them.
 */
class LayerBoundaryTest {

	private static JavaClasses production;

	@BeforeAll
	static void importProductionClasses() {
		production = new ClassFileImporter()
				.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("com.vidacruz.clinical", "com.vidacruz.clinicalassistantservice");
	}

	@Test
	void applicationDoesNotDependOnInfrastructure() {
		noClasses()
				.that().resideInAPackage("com.vidacruz.clinical.application..")
				.should().dependOnClassesThat().resideInAPackage("com.vidacruz.clinical.infrastructure..")
				.because("dependencies point inward: adapters implement domain ports, the application never imports them")
				.check(production);
	}

	@Test
	void repositoryAndMetricsPortsLiveInDomainPorts() {
		classes()
				.that().haveSimpleNameEndingWith("Repository").or().haveSimpleNameEndingWith("Metrics")
				.and().resideInAPackage("com.vidacruz.clinical.domain..")
				.should().resideInAPackage("com.vidacruz.clinical.domain.ports..")
				.because("a port is a contract owned by the domain; its implementation belongs to an adapter")
				.check(production);
	}

}
