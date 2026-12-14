package com.homebanking.payments;

import com.homebanking.payments.config.PaymentsConfig;
import com.homebanking.payments.domain.BillerCatalog;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** AC-012-10: the catalog is validated when the context starts; an invalid one stops the service. */
class StartupConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(ctx -> ctx.getBeanFactory().setConversionService(
                    org.springframework.boot.convert.ApplicationConversionService.getSharedInstance()))
            .withUserConfiguration(PaymentsConfig.class);

    private static String[] biller(int index, String id, String name, String category, String currency,
                                   String pattern) {
        String p = "payments.billers[" + index + "].";
        List<String> values = new ArrayList<>();
        if (id != null) {
            values.add(p + "id=" + id);
        }
        if (name != null) {
            values.add(p + "name=" + name);
        }
        if (category != null) {
            values.add(p + "category=" + category);
        }
        if (currency != null) {
            values.add(p + "currency=" + currency);
        }
        if (pattern != null) {
            values.add(p + "reference-pattern=" + pattern);
        }
        return values.toArray(String[]::new);
    }

    private static String[] join(String[]... parts) {
        List<String> all = new ArrayList<>();
        for (String[] part : parts) {
            all.addAll(List.of(part));
        }
        return all.toArray(String[]::new);
    }

    private void assertFails(String[]... parts) {
        runner.withPropertyValues(join(parts)).run(c -> assertThat(c).hasFailed());
    }

    // AC-012-10: a valid catalog starts
    @Test
    void validCatalog_starts() {
        runner.withPropertyValues(join(
                biller(0, "northern-electric", "Northern Electric", "ELECTRICITY", "ARS", "\\d{8,12}"),
                biller(1, "atlas-insurance", "Atlas Insurance", "INSURANCE", "USD", "POL-\\d{7}"))).run(c -> {
            assertThat(c).hasNotFailed();
            assertThat(c.getBean(BillerCatalog.class).all()).hasSize(2);
        });
    }

    // AC-012-10
    @Test
    void emptyCatalog_failsTheStartup() {
        runner.run(c -> assertThat(c).hasFailed());
    }

    // AC-012-10
    @Test
    void repeatedId_failsTheStartup() {
        assertFails(biller(0, "same-id", "A", "GAS", "ARS", "\\d+"), biller(1, "same-id", "B", "GAS", "ARS", "\\d+"));
    }

    // AC-012-10
    @Test
    void malformedId_failsTheStartup() {
        assertFails(biller(0, "Bad_Id", "A", "GAS", "ARS", "\\d+"));
        assertFails(biller(0, "ab", "A", "GAS", "ARS", "\\d+"));
    }

    // AC-012-10
    @Test
    void unknownCategoryOrCurrency_failsTheStartup() {
        assertFails(biller(0, "good-id", "A", "FOOD", "ARS", "\\d+"));
        assertFails(biller(0, "good-id", "A", "GAS", "EUR", "\\d+"));
        assertFails(biller(0, "good-id", "A", null, "ARS", "\\d+"));
        assertFails(biller(0, "good-id", "A", "GAS", null, "\\d+"));
    }

    // AC-012-10
    @Test
    void blankOrTooLongName_failsTheStartup() {
        assertFails(biller(0, "good-id", "", "GAS", "ARS", "\\d+"));
        assertFails(biller(0, "good-id", null, "GAS", "ARS", "\\d+"));
        assertFails(biller(0, "good-id", "x".repeat(61), "GAS", "ARS", "\\d+"));
    }

    // AC-012-10
    @Test
    void patternThatDoesNotCompile_failsTheStartup() {
        assertFails(biller(0, "good-id", "A", "GAS", "ARS", "(["));
        assertFails(biller(0, "good-id", "A", "GAS", "ARS", null));
    }
}
