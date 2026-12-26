package dev.wasdevv.crew.web;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(packages = "dev.wasdevv.crew", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule domainDependsOnlyOnTheJdk = classes()
            .that().resideInAPackage("..crew.domain..")
            .should().onlyDependOnClassesThat().resideInAnyPackage("dev.wasdevv.crew.domain..", "java..");

    @ArchTest
    static final ArchRule applicationDependsOnlyOnDomain = classes()
            .that().resideInAPackage("..crew.application..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage("dev.wasdevv.crew.application..", "dev.wasdevv.crew.domain..", "java..");

    @ArchTest
    static final ArchRule infrastructureDoesNotKnowTheWeb = noClasses()
            .that().resideInAPackage("..crew.infrastructure..")
            .should().dependOnClassesThat().resideInAPackage("..crew.web..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule controllersDoNotReachInfrastructure = noClasses()
            .that().haveSimpleNameEndingWith("Controller")
            .should().dependOnClassesThat().resideInAnyPackage("..crew.infrastructure..", "java.sql..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule controllersUseServicesInsteadOfRepositories = noClasses()
            .that().haveSimpleNameEndingWith("Controller")
            .should().dependOnClassesThat().haveSimpleNameEndingWith("Repository");
}
