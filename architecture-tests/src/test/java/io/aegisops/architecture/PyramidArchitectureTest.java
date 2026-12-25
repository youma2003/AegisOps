package io.aegisops.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.Architectures;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * The Pyramid rules of docs/architecture.md, checked on the compiled classes of every module (tests excluded).
 * <pre>
 *   ws (REST, Kafka listeners, gRPC servers)  ──► service-api (the facade)
 *   service-impl ──► service-api, dal-api, other modules' service-api, extension APIs
 *   dal-jpa / dal-messaging / dal-grpc ──► dal-api
 *   infra (records, enums) ◄── everyone
 * </pre>
 * Nothing calls a ws class or a dal implementation directly: Spring wires them in the apps (not checked here).
 * A failure message names the class and the forbidden dependency.
 */
class PyramidArchitectureTest {

    static JavaClasses classes;

    @BeforeAll
    static void importEverything() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("io.aegisops");
    }

    @Nested
    @DisplayName("Inside each module, the tiers only call downwards")
    class Tiers {

        /** The package of each tier; the modules do not all name them the same way, so the list is explicit. */
        private Architectures.LayeredArchitecture pyramid(String m, String dalApi, String serviceApi, String... serviceImpl) {
            String root = "io.aegisops." + m;
            return Architectures.layeredArchitecture().consideringOnlyDependenciesInLayers()
                    .layer("ws").definedBy(root + ".ws..")
                    .layer("service-api").definedBy(serviceApi)
                    .layer("service-impl").definedBy(serviceImpl)
                    .layer("dal-api").definedBy(dalApi)
                    .layer("dal-impl").definedBy(root + ".dal.jpa..", root + ".dal.messaging..", root + ".dal.grpc..")
                    .layer("infra").definedBy(root + ".infra..")

                    .whereLayer("ws").mayNotBeAccessedByAnyLayer()
                    .whereLayer("service-impl").mayNotBeAccessedByAnyLayer()
                    .whereLayer("dal-impl").mayNotBeAccessedByAnyLayer()
                    .whereLayer("dal-api").mayOnlyBeAccessedByLayers("service-impl", "dal-impl")
                    .whereLayer("service-api").mayOnlyBeAccessedByLayers("ws", "service-impl");
        }

        @Test
        void commander() {
            pyramid("commander", "io.aegisops.commander.dal", "io.aegisops.commander.service.api..",
                    "io.aegisops.commander.service.impl..").check(classes);
        }

        @Test
        void shield() {
            pyramid("shield", "io.aegisops.shield.dal.api..", "io.aegisops.shield.service.api..",
                    "io.aegisops.shield.service.impl..").check(classes);
        }

        @Test
        void telemetry() {
            pyramid("telemetry", "io.aegisops.telemetry.dal", "io.aegisops.telemetry.api..",
                    "io.aegisops.telemetry.service", "io.aegisops.telemetry.service.crud..").check(classes);
        }
    }

    @Nested
    @DisplayName("Between modules, only facades and gRPC clients")
    class BetweenModules {

        @ParameterizedTest(name = "{0} reaches the other modules only through their service-api or gRPC client")
        @ValueSource(strings = {"telemetry", "shield", "commander"})
        void onlyThroughTheFacade(String module) {
            String[] internals = java.util.stream.Stream.of("telemetry", "shield", "commander")
                    .filter(other -> !other.equals(module))
                    .flatMap(other -> java.util.stream.Stream.of(
                            "io.aegisops." + other + ".dal..", "io.aegisops." + other + ".ws..",
                            "io.aegisops." + other + ".service.impl..", "io.aegisops." + other + ".service.crud..",
                            "io.aegisops." + other + ".service"))
                    .toArray(String[]::new);
            noClasses().that().resideInAPackage("io.aegisops." + module + "..")
                    .should().dependOnClassesThat().resideInAnyPackage(internals)
                    .because("another module's database, endpoints and implementation are private to it")
                    .check(classes);
        }

        @Test
        void theModulesDoNotFormACycle() {
            slices().matching("io.aegisops.(telemetry|shield|commander)..").namingSlices("$1")
                    .should().beFreeOfCycles().check(classes);
        }
    }

    @Nested
    @DisplayName("Shared code and the LLM extension")
    class SharedCode {

        @Test
        void coreKnowsNoModule() {
            noClasses().that().resideInAPackage("io.aegisops.core..")
                    .should().dependOnClassesThat().resideInAnyPackage("io.aegisops.telemetry..",
                            "io.aegisops.shield..", "io.aegisops.commander..")
                    .because("core is the base of every pyramid").check(classes);
        }

        @Test
        void infraHoldsOnlyData() {
            noClasses().that().resideInAPackage("..infra..")
                    .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.persistence..",
                            "org.apache.kafka..", "io.grpc..")
                    .because("infra is plain records and enums, usable from every tier").check(classes);
        }

        @Test
        void theExtensionApiKnowsNoDriver() {
            noClasses().that().resideInAPackage("io.aegisops.commander.llm.api..")
                    .should().dependOnClassesThat().resideInAnyPackage("io.aegisops.commander.llm.rules..",
                            "io.aegisops.commander.llm.ollama..", "dev.langchain4j..")
                    .check(classes);
        }

        @Test
        void commanderUsesThePlannerOnlyThroughTheExtensionApi() {
            noClasses().that().resideInAPackage("io.aegisops.commander.service..")
                    .should().dependOnClassesThat().resideInAnyPackage("io.aegisops.commander.llm.ollama..",
                            "io.aegisops.commander.llm.rules..", "dev.langchain4j..")
                    .because("the LLM is a driver: swapping it must not touch commander").check(classes);
        }

        @Test
        void jpaEntitiesStayInTheDal() {
            ArchRule rule = classes().that().areAnnotatedWith("jakarta.persistence.Entity")
                    .should().resideInAPackage("..dal.jpa..");
            rule.check(classes);
        }
    }
}
