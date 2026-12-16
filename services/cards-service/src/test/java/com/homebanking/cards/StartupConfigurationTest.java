package com.homebanking.cards;

import com.homebanking.cards.config.CardsConfig;
import com.homebanking.cards.domain.CardPolicy;
import com.homebanking.cards.domain.MerchantCatalog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** AC-016-02: every invalid value of the card product or the catalog stops the startup. */
class StartupConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(ctx -> ctx.getBeanFactory().setConversionService(
                    org.springframework.boot.convert.ApplicationConversionService.getSharedInstance()))
            .withUserConfiguration(CardsConfig.class);

    private static Map<String, String> base() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("cards.credit-limit", "500000.00");
        values.put("cards.installment-options[0]", "1");
        values.put("cards.installment-options[1]", "3");
        values.put("cards.installment-options[2]", "6");
        values.put("cards.installment-options[3]", "12");
        values.put("cards.financing-rate", "80.00");
        values.put("cards.minimum-payment-percent", "10.00");
        values.put("cards.minimum-payment-floor", "1000.00");
        values.put("cards.cycle-days", "30");
        values.put("cards.due-days", "10");
        values.put("cards.day-length", "1d");
        values.put("cards.merchants[0].id", "urban-market");
        values.put("cards.merchants[0].name", "Urban Market");
        values.put("cards.merchants[0].category", "SUPERMARKET");
        values.put("cards.merchants[1].id", "pixel-store");
        values.put("cards.merchants[1].name", "Pixel Store");
        values.put("cards.merchants[1].category", "ELECTRONICS");
        return values;
    }

    /** Applies "key=value" overrides; "-prefix" removes every property that starts with the prefix. */
    private static String[] with(String... overrides) {
        Map<String, String> values = base();
        for (String override : overrides) {
            if (override.startsWith("-")) {
                String prefix = override.substring(1);
                values.keySet().removeIf(k -> k.startsWith(prefix));
            } else {
                int eq = override.indexOf('=');
                values.put(override.substring(0, eq), override.substring(eq + 1));
            }
        }
        return values.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toArray(String[]::new);
    }

    private void assertFails(String... overrides) {
        runner.withPropertyValues(with(overrides)).run(c -> assertThat(c).as(String.join(" ", overrides)).hasFailed());
    }

    // AC-016-02
    @Test
    void validConfiguration_starts() {
        runner.withPropertyValues(with()).run(c -> {
            assertThat(c).hasNotFailed();
            assertThat(c.getBean(CardPolicy.class).creditLimit().amount()).isEqualByComparingTo("500000.00");
            assertThat(c.getBean(MerchantCatalog.class).all()).hasSize(2);
        });
    }

    // AC-016-02: credit-limit > 0, <= 1000000.00, <= 2 decimals
    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "-1.00", "1000000.01", "2000000.00", "100.123", "abc", ""})
    void invalidCreditLimit_failsTheStartup(String value) {
        assertFails("cards.credit-limit=" + value);
    }

    // AC-016-02
    @ParameterizedTest
    @ValueSource(strings = {"1000000.00", "0.01", "1"})
    void validCreditLimit_isAccepted(String value) {
        runner.withPropertyValues(with("cards.credit-limit=" + value)).run(c -> assertThat(c).hasNotFailed());
    }

    // AC-016-02: the limit is required
    @Test
    void missingCreditLimit_failsTheStartup() {
        assertFails("-cards.credit-limit");
    }

    // AC-016-02: installment options must contain 1, each 1..24, no repeats
    @Test
    void invalidInstallmentOptions_failTheStartup() {
        assertFails("-cards.installment-options", "cards.installment-options[0]=3", "cards.installment-options[1]=6");
        assertFails("-cards.installment-options");
        assertFails("cards.installment-options[4]=0");
        assertFails("cards.installment-options[4]=25");
        assertFails("cards.installment-options[4]=-3");
        assertFails("cards.installment-options[4]=3"); // repeat
        assertFails("cards.installment-options[4]=1"); // repeat
    }

    // AC-016-02
    @Test
    void installmentOptionsUpTo24_areAccepted() {
        runner.withPropertyValues(with("cards.installment-options[4]=24", "cards.installment-options[5]=2"))
                .run(c -> assertThat(c).hasNotFailed());
    }

    // AC-016-02: financing-rate > 0, <= 200.00, <= 2 decimals
    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "-1", "200.01", "300", "80.001", "abc", ""})
    void invalidFinancingRate_failsTheStartup(String value) {
        assertFails("cards.financing-rate=" + value);
    }

    // AC-016-02
    @ParameterizedTest
    @ValueSource(strings = {"200.00", "0.01", "80"})
    void validFinancingRate_isAccepted(String value) {
        runner.withPropertyValues(with("cards.financing-rate=" + value)).run(c -> assertThat(c).hasNotFailed());
    }

    // AC-016-02: minimum-payment-percent > 0 and <= 100.00
    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "-5", "100.01", "abc", ""})
    void invalidMinimumPercent_failsTheStartup(String value) {
        assertFails("cards.minimum-payment-percent=" + value);
    }

    // AC-016-02
    @Test
    void minimumPercent100_isAccepted() {
        runner.withPropertyValues(with("cards.minimum-payment-percent=100.00")).run(c -> assertThat(c).hasNotFailed());
    }

    // AC-016-02: minimum-payment-floor >= 0
    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "-1000.00", "abc", ""})
    void invalidMinimumFloor_failsTheStartup(String value) {
        assertFails("cards.minimum-payment-floor=" + value);
    }

    // AC-016-02
    @Test
    void minimumFloorZero_isAccepted() {
        runner.withPropertyValues(with("cards.minimum-payment-floor=0.00")).run(c -> assertThat(c).hasNotFailed());
    }

    // AC-016-02: cycle-days > 0; due-days > 0 and < cycle-days
    @Test
    void invalidCycleAndDueDays_failTheStartup() {
        assertFails("cards.cycle-days=0");
        assertFails("cards.cycle-days=-30");
        assertFails("cards.due-days=0");
        assertFails("cards.due-days=-1");
        assertFails("cards.due-days=30"); // equal to cycle-days
        assertFails("cards.due-days=31");
        assertFails("cards.cycle-days=10", "cards.due-days=10");
    }

    // AC-016-02
    @Test
    void dueDaysJustBelowCycleDays_isAccepted() {
        runner.withPropertyValues(with("cards.due-days=29")).run(c -> assertThat(c).hasNotFailed());
    }

    // AC-016-02: day-length > 0
    @ParameterizedTest
    @ValueSource(strings = {"0s", "-1m", "-1d"})
    void nonPositiveDayLength_failsTheStartup(String value) {
        assertFails("cards.day-length=" + value);
    }

    // AC-016-02
    @Test
    void positiveDayLength_isAccepted() {
        runner.withPropertyValues(with("cards.day-length=1m")).run(c -> {
            assertThat(c).hasNotFailed();
            assertThat(c.getBean(CardPolicy.class).dayLength()).isEqualTo(Duration.ofMinutes(1));
        });
    }

    // AC-016-02: an empty merchant list fails
    @Test
    void emptyMerchantList_failsTheStartup() {
        assertFails("-cards.merchants");
    }

    // AC-016-02: merchant id [a-z0-9-]{3,40}, unique
    @ParameterizedTest
    @ValueSource(strings = {"ab", "Urban", "urban_market", "urban market", "ñandu-shop",
            "a234567890123456789012345678901234567890x"})
    void invalidMerchantId_failsTheStartup(String id) {
        assertFails("cards.merchants[1].id=" + id);
    }

    // AC-016-02
    @Test
    void repeatedMerchantId_failsTheStartup() {
        assertFails("cards.merchants[1].id=urban-market");
    }

    // AC-016-02
    @Test
    void merchantIdBoundaries_areAccepted() {
        runner.withPropertyValues(with("cards.merchants[1].id=abc")).run(c -> assertThat(c).hasNotFailed());
        runner.withPropertyValues(with("cards.merchants[1].id=" + "a".repeat(40)))
                .run(c -> assertThat(c).hasNotFailed());
    }

    // AC-016-02: name 1..60 characters
    @Test
    void invalidMerchantName_failsTheStartup() {
        assertFails("cards.merchants[1].name=" + "n".repeat(61));
        assertFails("-cards.merchants[1].name");
        assertFails("cards.merchants[1].name=   ");
    }

    // AC-016-02
    @Test
    void merchantNameOf60Characters_isAccepted() {
        runner.withPropertyValues(with("cards.merchants[1].name=" + "n".repeat(60)))
                .run(c -> assertThat(c).hasNotFailed());
    }

    // AC-016-02: category one of the eight
    @ParameterizedTest
    @ValueSource(strings = {"GROCERIES", "supermarket", "", "TOYS"})
    void unknownMerchantCategory_failsTheStartup(String category) {
        assertFails("cards.merchants[1].category=" + category);
    }

    // AC-016-02
    @Test
    void missingMerchantCategory_failsTheStartup() {
        assertFails("-cards.merchants[1].category");
    }

    // AC-016-02
    @ParameterizedTest
    @ValueSource(strings = {"SUPERMARKET", "ELECTRONICS", "FUEL", "RESTAURANT", "CLOTHING", "TRAVEL", "ENTERTAINMENT",
            "HEALTH"})
    void everyDocumentedCategory_isAccepted(String category) {
        runner.withPropertyValues(with("cards.merchants[1].category=" + category))
                .run(c -> assertThat(c).hasNotFailed());
    }
}
