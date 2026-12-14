package com.homebanking.payments.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BillerTest {

    private static Biller biller(String id, String name, String pattern) {
        return new Biller(id, name, BillerCategory.ELECTRICITY, Currency.ARS, pattern);
    }

    // AC-012-02: the whole reference must match
    @Test
    void validatePayment_matchesTheWholeReference() {
        Biller b = biller("northern-electric", "Northern Electric", "\\d{8,12}");

        b.validatePayment(Currency.ARS, "12345678");
        assertThatThrownBy(() -> b.validatePayment(Currency.ARS, "1234567"))
                .isInstanceOf(InvalidCustomerReferenceException.class);
        assertThatThrownBy(() -> b.validatePayment(Currency.ARS, "x12345678"))
                .isInstanceOf(InvalidCustomerReferenceException.class);
        assertThatThrownBy(() -> b.validatePayment(Currency.ARS, "12345678x"))
                .isInstanceOf(InvalidCustomerReferenceException.class);
        assertThatThrownBy(() -> b.validatePayment(Currency.ARS, null))
                .isInstanceOf(InvalidCustomerReferenceException.class);
    }

    // AC-012-02: currency is checked before the reference
    @Test
    void validatePayment_currencyMismatchWinsOverTheReference() {
        Biller b = biller("northern-electric", "Northern Electric", "\\d{8,12}");

        assertThatThrownBy(() -> b.validatePayment(Currency.USD, "bad"))
                .isInstanceOf(CurrencyMismatchException.class);
    }

    // AC-012-10
    @ParameterizedTest
    @ValueSource(strings = {"ab", "Upper-case", "has space", "under_score", ""})
    void malformedId_isRejected(String id) {
        assertThatThrownBy(() -> biller(id, "Name", "\\d+")).isInstanceOf(IllegalArgumentException.class);
    }

    // AC-012-10
    @Test
    void blankOrTooLongName_andBadPattern_areRejected() {
        assertThatThrownBy(() -> biller("abc", " ", "\\d+")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> biller("abc", "x".repeat(61), "\\d+")).isInstanceOf(IllegalArgumentException.class);
        assertThat(biller("abc", "x".repeat(60), "\\d+").name()).hasSize(60);
        assertThatThrownBy(() -> biller("abc", "Name", "([")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> biller("abc", "Name", "")).isInstanceOf(IllegalArgumentException.class);
    }

    // AC-012-10
    @Test
    void catalog_rejectsEmptyAndRepeatedIds_andOrdersByName() {
        assertThatThrownBy(() -> new BillerCatalog(List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BillerCatalog(List.of(biller("abc", "A", "\\d"), biller("abc", "B", "\\d"))))
                .isInstanceOf(IllegalArgumentException.class);

        BillerCatalog catalog = new BillerCatalog(List.of(biller("zzz", "Zeta", "\\d"), biller("aaa", "Alpha", "\\d")));

        assertThat(catalog.all()).extracting(Biller::name).containsExactly("Alpha", "Zeta");
        assertThat(catalog.find("zzz")).isPresent();
        assertThat(catalog.find("nope")).isEmpty();
    }
}
