package com.vidacruz.triageservice.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * Dependencies point inward: the application layer reaches the domain, never an adapter. Ports that the domain owns
 * (repositories and metrics) live in {@code domain.port} so the rule above can see them.
 */
class LayerBoundaryTest {

	private static JavaClasses production;

	@BeforeAll
	static void importProductionClasses() {
		production = new ClassFileImporter()
				.withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("com.vidacruz.triageservice");
	}

	@Test
	void applicationDoesNotDependOnInfrastructure() {
		noClasses()
				.that().resideInAPackage("com.vidacruz.triageservice.application..")
				.should().dependOnClassesThat().resideInAPackage("com.vidacruz.triageservice.infrastructure..")
				.as("Application classes must depend on the domain, not on adapters")
				.check(production);
	}

	@Test
	void repositoryAndMetricsPortsLiveInDomainPort() {
		classes()
				.that().haveSimpleNameEndingWith("Repository").or().haveSimpleNameEndingWith("Metrics")
				.and().resideInAPackage("com.vidacruz.triageservice.domain..")
				.should().resideInAPackage("com.vidacruz.triageservice.domain.port..")
				.as("Repository and metrics ports owned by the domain belong in domain.port")
				.check(production);
	}
}
