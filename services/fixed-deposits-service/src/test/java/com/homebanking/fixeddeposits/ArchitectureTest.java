package com.homebanking.fixeddeposits;

import com.homebanking.testing.architecture.HexagonalArchitectureRules;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** SPEC-000 §4: the hexagonal rules applied to this service's own package. */
// AC-000-03
@AnalyzeClasses(packages = ArchitectureTest.BASE_PACKAGE, importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    static final String BASE_PACKAGE = "com.homebanking.fixeddeposits";

    @ArchTest
    static final ArchRule domainIsFrameworkFree =
            HexagonalArchitectureRules.domainDoesNotDependOnFrameworksOrOuterLayers(BASE_PACKAGE);

    @ArchTest
    static final ArchRule applicationDoesNotDependOnAdapters =
            HexagonalArchitectureRules.applicationDoesNotDependOnAdaptersOrInfrastructure(BASE_PACKAGE);

    @ArchTest
    static final ArchRule inboundAdaptersDoNotDependOnOutbound =
            HexagonalArchitectureRules.inboundAdaptersDoNotDependOnOutboundAdapters(BASE_PACKAGE);

    @ArchTest
    static final ArchRule outboundAdaptersDoNotDependOnInbound =
            HexagonalArchitectureRules.outboundAdaptersDoNotDependOnInboundAdapters(BASE_PACKAGE);

    @ArchTest
    static final ArchRule noPackageCycles = HexagonalArchitectureRules.noPackageCycles(BASE_PACKAGE);

    @ArchTest
    static final ArchRule entitiesOnlyInPersistenceAdapter =
            HexagonalArchitectureRules.entitiesResideInPersistenceAdapter(BASE_PACKAGE);
}
