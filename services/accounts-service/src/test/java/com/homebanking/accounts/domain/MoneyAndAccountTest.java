package com.homebanking.accounts.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Plain unit tests of the domain rules (SPEC-003 Domain, AC-003-05..07, AC-003-14). */
class MoneyAndAccountTest {

    private static Money ars(String amount) {
        return Money.of(new BigDecimal(amount), Currency.ARS);
    }

    @Test
    void money_isAlwaysScaleTwo() {
        assertThat(ars("10").amount().toPlainString()).isEqualTo("10.00");
        assertThat(ars("10.5").amount().toPlainString()).isEqualTo("10.50");
        assertThat(ars("0").amount().scale()).isEqualTo(2);
    }

    @Test
    void money_withMoreThanTwoDecimals_isRejected_notRounded() {
        assertThatThrownBy(() -> ars("1.001")).isInstanceOf(InvalidAmountException.class);
        assertThatThrownBy(() -> ars("1.005")).isInstanceOf(InvalidAmountException.class);
    }

    @Test
    void money_negativeOrNull_isRejected() {
        assertThatThrownBy(() -> ars("-0.01")).isInstanceOf(InvalidAmountException.class);
        assertThatThrownBy(() -> Money.of(null, Currency.ARS)).isInstanceOf(InvalidAmountException.class);
    }

    @Test
    void requested_zeroAndAboveMax_areRejected_maxIsAccepted() {
        assertThatThrownBy(() -> Money.requested(new BigDecimal("0.00"), Currency.ARS))
                .isInstanceOf(InvalidAmountException.class);
        assertThatThrownBy(() -> Money.requested(new BigDecimal("1000000.01"), Currency.ARS))
                .isInstanceOf(InvalidAmountException.class);
        assertThat(Money.requested(new BigDecimal("1000000.00"), Currency.ARS).amount())
                .isEqualByComparingTo("1000000.00");
        assertThat(Money.requested(new BigDecimal("0.01"), Currency.ARS).amount()).isEqualByComparingTo("0.01");
    }

    @Test
    void money_arithmeticAcrossCurrencies_isRejected() {
        Money usd = Money.of(new BigDecimal("1.00"), Currency.USD);
        assertThatThrownBy(() -> ars("1.00").add(usd)).isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> ars("1.00").subtract(usd)).isInstanceOf(CurrencyMismatchException.class);
    }

    @Test
    void money_subtractBelowZero_isRejected_andEqualityIgnoresScale() {
        assertThatThrownBy(() -> ars("1.00").subtract(ars("1.01"))).isInstanceOf(InvalidAmountException.class);
        assertThat(ars("1.00").subtract(ars("1.00"))).isEqualTo(ars("0"));
        assertThat(ars("5").add(ars("0.25")).amount()).isEqualByComparingTo("5.25");
    }

    private Account account(String balance) {
        return new Account(1L, "1234567890", UUID.randomUUID(), AccountType.CAJA_AHORRO, Currency.ARS, ars(balance),
                AccountStatus.ACTIVE, Instant.now());
    }

    @Test
    void account_open_startsAtZeroAndActive() {
        Account a = Account.open("1234567890", UUID.randomUUID(), AccountType.CAJA_AHORRO, Currency.USD, Instant.now());
        assertThat(a.balance().amount()).isEqualByComparingTo("0.00");
        assertThat(a.status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(a.currency()).isEqualTo(Currency.USD);
    }

    @Test
    void account_withBadNumber_isRejected() {
        assertThatThrownBy(() -> Account.open("123", UUID.randomUUID(), AccountType.CAJA_AHORRO, Currency.ARS,
                Instant.now())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void account_debit_exactlyTheBalance_leavesZero_andOneCentMoreIsInsufficientFunds() {
        Account a = account("100.00");
        assertThatThrownBy(() -> a.debit(ars("100.01"), EntryType.WITHDRAWAL, null, null, UUID.randomUUID(),
                Instant.now())).isInstanceOf(InsufficientFundsException.class);
        assertThat(a.balance().amount()).as("unchanged after a rejection").isEqualByComparingTo("100.00");

        LedgerEntry entry = a.debit(ars("100.00"), EntryType.WITHDRAWAL, null, null, UUID.randomUUID(), Instant.now());

        assertThat(a.balance().amount()).isEqualByComparingTo("0.00");
        assertThat(entry.balanceAfter().amount()).isEqualByComparingTo("0.00");
        assertThat(entry.entryType()).isEqualTo(EntryType.WITHDRAWAL);
    }

    @Test
    void account_creditThenDebit_keepsBalanceAfterEqualToBalance() {
        Account a = account("0.00");
        LedgerEntry in = a.credit(ars("10.10"), EntryType.DEPOSIT, "d", null, UUID.randomUUID(), Instant.now());
        assertThat(in.balanceAfter()).isEqualTo(a.balance());
        LedgerEntry out = a.debit(ars("0.10"), EntryType.TRANSFER_OUT, "d", "saga", UUID.randomUUID(), Instant.now());
        assertThat(out.balanceAfter()).isEqualTo(a.balance());
        assertThat(a.balance().amount()).isEqualByComparingTo("10.00");
    }

    @Test
    void account_wrongCurrency_isMismatch_wrongDirectionIsInvalidEntry() {
        Account a = account("10.00");
        Money usd = Money.of(new BigDecimal("1.00"), Currency.USD);
        assertThatThrownBy(() -> a.credit(usd, EntryType.DEPOSIT, null, null, UUID.randomUUID(), Instant.now()))
                .isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> a.debit(usd, EntryType.WITHDRAWAL, null, null, UUID.randomUUID(), Instant.now()))
                .isInstanceOf(CurrencyMismatchException.class);
        assertThatThrownBy(() -> a.credit(ars("1.00"), EntryType.WITHDRAWAL, null, null, UUID.randomUUID(),
                Instant.now())).isInstanceOf(InvalidEntryException.class);
        assertThatThrownBy(() -> a.debit(ars("1.00"), EntryType.DEPOSIT, null, null, UUID.randomUUID(),
                Instant.now())).isInstanceOf(InvalidEntryException.class);
        assertThat(a.balance().amount()).isEqualByComparingTo("10.00");
    }

    @Test
    void account_description_over140_isRejected() {
        Account a = account("10.00");
        assertThatThrownBy(() -> a.credit(ars("1.00"), EntryType.DEPOSIT, "x".repeat(141), null, UUID.randomUUID(),
                Instant.now())).isInstanceOf(RuntimeException.class);
        assertThat(a.credit(ars("1.00"), EntryType.DEPOSIT, "x".repeat(140), null, UUID.randomUUID(), Instant.now())
                .description()).hasSize(140);
    }

    @Test
    void account_isOwnedBy_onlyItsOwner() {
        UUID owner = UUID.randomUUID();
        Account a = new Account(null, "1234567890", owner, AccountType.CAJA_AHORRO, Currency.ARS, ars("0"),
                AccountStatus.ACTIVE, Instant.now());
        assertThat(a.isOwnedBy(owner)).isTrue();
        assertThat(a.isOwnedBy(UUID.randomUUID())).isFalse();
    }
}
