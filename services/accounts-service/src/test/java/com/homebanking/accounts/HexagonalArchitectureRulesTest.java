package com.homebanking.accounts;

import com.homebanking.testing.architecture.HexagonalArchitectureRules;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SPEC-000 §4: every rule of {@link HexagonalArchitectureRules} rejects its violation and accepts a clean layout.
 * Fixtures live in {@code com.homebanking.archfixture.*} (test sources, outside this service's package).
 */
class HexagonalArchitectureRulesTest {

    private static final String FIXTURES = "com.homebanking.archfixture.";

    private static boolean violates(String fixture, Function<String, ArchRule> rule) {
        String base = FIXTURES + fixture;
        JavaClasses classes = new ClassFileImporter().importPackages(base);
        return rule.apply(base).evaluate(classes).hasViolation();
    }

    private static boolean violatesAll(String fixture) {
        String base = FIXTURES + fixture;
        JavaClasses classes = new ClassFileImporter().importPackages(base);
        return HexagonalArchitectureRules.all(base).evaluate(classes).hasViolation();
    }

    // AC-000-03 (a domain class that imports Spring / JPA fails)
    @ParameterizedTest
    @ValueSource(strings = {"spring", "jpa", "jackson", "kafka", "domainapp"})
    void domainDependingOnFrameworksOrApplication_isRejected(String fixture) {
        assertThat(violates(fixture, HexagonalArchitectureRules::domainDoesNotDependOnFrameworksOrOuterLayers)).isTrue();
        assertThat(violatesAll(fixture)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"appadapter", "appjpa", "appweb"})
    void applicationDependingOnAdaptersJpaKafkaOrWeb_isRejected(String fixture) {
        assertThat(violates(fixture, HexagonalArchitectureRules::applicationDoesNotDependOnAdaptersOrInfrastructure))
                .isTrue();
        assertThat(violatesAll(fixture)).isTrue();
    }

    @Test
    void inboundAdapterDependingOnOutboundAdapter_isRejected() {
        assertThat(violates("inout", HexagonalArchitectureRules::inboundAdaptersDoNotDependOnOutboundAdapters)).isTrue();
        assertThat(violatesAll("inout")).isTrue();
    }

    @Test
    void outboundAdapterDependingOnInboundAdapter_isRejected() {
        assertThat(violates("outin", HexagonalArchitectureRules::outboundAdaptersDoNotDependOnInboundAdapters)).isTrue();
        assertThat(violatesAll("outin")).isTrue();
    }

    @Test
    void packageCycle_isRejected() {
        assertThat(violates("cycle", HexagonalArchitectureRules::noPackageCycles)).isTrue();
        assertThat(violatesAll("cycle")).isTrue();
    }

    @Test
    void entityOutsidePersistenceAdapter_isRejected() {
        assertThat(violates("entity", HexagonalArchitectureRules::entitiesResideInPersistenceAdapter)).isTrue();
        assertThat(violates("jpa", HexagonalArchitectureRules::entitiesResideInPersistenceAdapter)).isTrue();
    }

    @Test
    void cleanHexagonalLayout_passesEveryRule() {
        assertThat(violatesAll("clean")).isFalse();
    }

    // D-08: the rules pass on an empty skeleton
    @Test
    void emptySkeleton_passesEveryRule() {
        assertThat(violatesAll("empty")).isFalse();
    }

    @Test
    void messagingLibraryEntities_areAllowed() {
        JavaClasses classes = new ClassFileImporter().importPackages("com.homebanking.messaging");
        assertThat(HexagonalArchitectureRules.entitiesResideInPersistenceAdapter("com.homebanking.accounts")
                .evaluate(classes).hasViolation()).isFalse();
    }
}
