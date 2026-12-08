package com.homebanking.testing.architecture;

import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;

import java.util.List;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * Hexagonal architecture rules (SPEC-000 §4) for a service whose root package is {@code basePackage}
 * (e.g. {@code com.homebanking.accounts}). Every rule uses {@code allowEmptyShould(true)} so it passes on an empty
 * skeleton (D-08); nothing else is relaxed.
 * <pre>{@code
 * @AnalyzeClasses(packages = "com.homebanking.accounts", importOptions = ImportOption.DoNotIncludeTests.class)
 * class ArchitectureTest {
 *     @ArchTest
 *     static final ArchRule hexagonal = HexagonalArchitectureRules.all("com.homebanking.accounts");
 * }
 * }</pre>
 */
public final class HexagonalArchitectureRules {

    /** Package where the shared messaging entities ({@code OutboxMessage}, {@code ProcessedMessage}) live. */
    public static final String MESSAGING_LIBRARY_PACKAGE = "com.homebanking.messaging..";

    private HexagonalArchitectureRules() {
    }

    /** {@code domain} depends on nothing outside the JDK and the domain itself. */
    public static ArchRule domainDoesNotDependOnFrameworksOrOuterLayers(String basePackage) {
        return noClasses().that().resideInAPackage(basePackage + ".domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..",
                        "jakarta.persistence..",
                        "org.apache.kafka..",
                        "tools.jackson..",
                        "com.fasterxml.jackson..",
                        "..application..",
                        "..adapter..")
                .as("domain must not depend on Spring, JPA, Kafka, Jackson, application or adapters")
                .allowEmptyShould(true);
    }

    /** {@code application} depends on the domain, not on adapters or infrastructure types. */
    public static ArchRule applicationDoesNotDependOnAdaptersOrInfrastructure(String basePackage) {
        return noClasses().that().resideInAPackage(basePackage + ".application..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..adapter..",
                        "jakarta.persistence..",
                        "org.apache.kafka..",
                        "org.springframework.kafka..",
                        "org.springframework.web..")
                .as("application must not depend on adapters, JPA, Kafka or web types")
                .allowEmptyShould(true);
    }

    /** {@code adapter.in} does not depend on {@code adapter.out}. */
    public static ArchRule inboundAdaptersDoNotDependOnOutboundAdapters(String basePackage) {
        return noClasses().that().resideInAPackage(basePackage + ".adapter.in..")
                .should().dependOnClassesThat().resideInAPackage(basePackage + ".adapter.out..")
                .as("adapter.in must not depend on adapter.out")
                .allowEmptyShould(true);
    }

    /** {@code adapter.out} does not depend on {@code adapter.in}. */
    public static ArchRule outboundAdaptersDoNotDependOnInboundAdapters(String basePackage) {
        return noClasses().that().resideInAPackage(basePackage + ".adapter.out..")
                .should().dependOnClassesThat().resideInAPackage(basePackage + ".adapter.in..")
                .as("adapter.out must not depend on adapter.in")
                .allowEmptyShould(true);
    }

    /** No cycles between any two packages of the service (every package is a slice). */
    public static ArchRule noPackageCycles(String basePackage) {
        return slices().matching(basePackage + ".(**)")
                .should().beFreeOfCycles()
                .as("packages of " + basePackage + " must be free of cycles")
                .allowEmptyShould(true);
    }

    /** JPA entities live only in {@code adapter.out.persistence} (or in the messaging library). */
    public static ArchRule entitiesResideInPersistenceAdapter(String basePackage) {
        return classes().that().areAnnotatedWith("jakarta.persistence.Entity")
                .should().resideInAnyPackage(basePackage + ".adapter.out.persistence..", MESSAGING_LIBRARY_PACKAGE)
                .as("@Entity classes must reside in adapter.out.persistence")
                .allowEmptyShould(true);
    }

    /** Every rule above. */
    public static List<ArchRule> rules(String basePackage) {
        return List.of(
                domainDoesNotDependOnFrameworksOrOuterLayers(basePackage),
                applicationDoesNotDependOnAdaptersOrInfrastructure(basePackage),
                inboundAdaptersDoNotDependOnOutboundAdapters(basePackage),
                outboundAdaptersDoNotDependOnInboundAdapters(basePackage),
                noPackageCycles(basePackage),
                entitiesResideInPersistenceAdapter(basePackage));
    }

    /** Every rule above as one rule (each violation is still reported separately). */
    public static ArchRule all(String basePackage) {
        List<ArchRule> rules = rules(basePackage);
        CompositeArchRule composite = CompositeArchRule.of(rules.getFirst());
        for (ArchRule rule : rules.subList(1, rules.size())) {
            composite = composite.and(rule);
        }
        return composite.allowEmptyShould(true);
    }
}
