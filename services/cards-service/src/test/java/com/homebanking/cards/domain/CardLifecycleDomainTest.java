package com.homebanking.cards.domain;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The worked example of SPEC-016 and the debt invariant, on the pure domain with a hand-driven timeline. */
class CardLifecycleDomainTest {

    static final Instant T0 = Instant.parse("2026-12-01T00:00:00Z");

    CardPolicy policy = CardPolicyTest.policy();
    Merchant urban = new Merchant("urban-market", "Urban Market", MerchantCategory.SUPERMARKET);
    Card card;
    final List<Purchase> purchases = new ArrayList<>();
    final List<CardPayment> payments = new ArrayList<>();
    final List<Statement> statements = new ArrayList<>();

    @BeforeEach
    void issue() {
        card = Card.issue(UUID.randomUUID(), UUID.randomUUID(), "1234", policy, T0);
    }

    static Instant day(int d) {
        return T0.plus(Duration.ofDays(d));
    }

    static Money ars(String amount) {
        return CardPolicyTest.ars(amount);
    }

    static void assertMoney(Money actual, String expected) {
        assertThat(actual.amount()).isEqualByComparingTo(expected);
    }

    Purchase buy(String amount, int installments, Instant at, CardStatus status) {
        Purchase p = Purchase.create(UUID.randomUUID(), card.id(), urban, ars(amount), installments, at, policy);
        card.registerPurchase(ars(amount), status);
        purchases.add(p);
        return p;
    }

    /** A COMPLETED payment created at the instant. */
    CardPayment pay(String amount, Instant at) {
        CardPayment p = CardPayment.start(UUID.randomUUID(), card, "0000000001", ars(amount), at,
                TimeoutPolicy.defaults(), "corr");
        p.onDebited(CardPayment.debitOperationId(p.id()), at.plusSeconds(1));
        card.onPaymentCompleted(p.amount());
        payments.add(p);
        return p;
    }

    Statement close() {
        Statement previous = statements.isEmpty() ? null : statements.getLast();
        Instant periodStart = previous == null ? card.issuedAt() : previous.closingAt();
        Instant closing = card.nextClosingAt();
        Money paidInDue = previous == null ? Money.zero(Currency.ARS)
                : sum(previous.closingAt(), previous.dueAt());
        List<CardPayment> inPeriod = payments.stream()
                .filter(p -> p.createdAt().isAfter(periodStart) && !p.createdAt().isAfter(closing)).toList();
        List<Purchase> unbilled = purchases.stream().filter(p -> !p.fullyBilled()).toList();
        Statement s = Statement.close(policy, card, previous, unbilled, inPeriod, paidInDue);
        statements.add(s);
        card.onStatementClosed(s, policy);
        return s;
    }

    Money sum(Instant afterExclusive, Instant untilInclusive) {
        Money total = Money.zero(Currency.ARS);
        for (CardPayment p : payments) {
            if (p.createdAt().isAfter(afterExclusive) && !p.createdAt().isAfter(untilInclusive)) {
                total = total.plus(p.amount());
            }
        }
        return total;
    }

    /** debt = sum of unbilled installments + outstanding of the last statement. */
    void assertDebtInvariant() {
        Money unbilled = Money.zero(Currency.ARS);
        for (Purchase p : purchases) {
            unbilled = unbilled.plus(p.unbilledAmount());
        }
        Money outstanding = Money.zero(Currency.ARS);
        if (!statements.isEmpty()) {
            Statement last = statements.getLast();
            Money paidAfter = sum(last.closingAt(), Instant.MAX);
            outstanding = last.totalBalance().minusFloorZero(paidAfter);
        }
        assertThat(card.debt().amount()).as("debt = unbilled + outstanding")
                .isEqualByComparingTo(unbilled.plus(outstanding).amount());
    }

    CardStatus statusAt(Instant now) {
        Statement due = null;
        for (Statement s : statements) {
            if (!s.dueAt().isAfter(now)) {
                due = s;
            }
        }
        if (due == null) {
            return CardStatus.ACTIVE;
        }
        Money paid = sum(due.closingAt(), Instant.MAX);
        return due.minimumPayment().isGreaterThan(paid) ? CardStatus.BLOCKED : CardStatus.ACTIVE;
    }

    // AC-016-06: the worked example, statement by statement
    @Test
    void workedExample_matchesTheSpecExactly() {
        assertMoney(card.creditLimit(), "500000.00");
        buy("30000.00", 3, day(2), CardStatus.ACTIVE);
        buy("1500.00", 1, day(3), CardStatus.ACTIVE);
        assertDebtInvariant();

        // statement 1
        Statement s1 = close();
        assertThat(s1.number()).isEqualTo(1);
        assertThat(s1.periodStart()).isEqualTo(T0);
        assertThat(s1.closingAt()).isEqualTo(day(30));
        assertThat(s1.dueAt()).isEqualTo(day(40));
        assertMoney(s1.previousBalance(), "0.00");
        assertMoney(s1.payments(), "0.00");
        assertMoney(s1.interest(), "0.00");
        assertMoney(s1.charges(), "11500.00");
        assertMoney(s1.totalBalance(), "11500.00");
        assertMoney(s1.minimumPayment(), "1150.00");
        assertMoney(card.debt(), "31500.00");
        assertMoney(card.availableCredit(), "468500.00");
        assertThat(s1.lines()).hasSize(2);
        assertDebtInvariant();

        // a payment of 5000.00 before the due date
        pay("5000.00", day(33));
        assertMoney(card.debt(), "26500.00");
        assertMoney(s1.totalBalance().minusFloorZero(sum(day(30), Instant.MAX)), "6500.00");
        assertDebtInvariant();
        assertThat(statusAt(day(45))).isEqualTo(CardStatus.ACTIVE);

        // statement 2
        Statement s2 = close();
        assertThat(s2.number()).isEqualTo(2);
        assertThat(s2.periodStart()).isEqualTo(day(30));
        assertThat(s2.closingAt()).isEqualTo(day(60));
        assertThat(s2.dueAt()).isEqualTo(day(70));
        assertMoney(s2.previousBalance(), "11500.00");
        assertMoney(s2.payments(), "5000.00");
        assertMoney(s2.interest(), "433.33");
        assertMoney(s2.charges(), "10000.00");
        assertMoney(s2.totalBalance(), "16933.33");
        assertMoney(s2.minimumPayment(), "1693.33");
        assertMoney(card.debt(), "26933.33");
        assertDebtInvariant();
        assertThat(s2.lines()).extracting(StatementLine::type).containsExactlyInAnyOrder(
                StatementLine.Type.INSTALLMENT, StatementLine.Type.PAYMENT, StatementLine.Type.INTEREST);

        // nothing paid by the due date of statement 2 -> BLOCKED, then ACTIVE again after 1693.33
        assertThat(statusAt(day(69))).isEqualTo(CardStatus.ACTIVE);
        assertThat(statusAt(day(70))).isEqualTo(CardStatus.BLOCKED);
        assertThatThrownBy(() -> card.registerPurchase(ars("10.00"), CardStatus.BLOCKED))
                .isInstanceOf(CardBlockedException.class);
        pay("1693.33", day(71));
        assertThat(statusAt(day(72))).isEqualTo(CardStatus.ACTIVE);
        assertMoney(card.debt(), "25240.00");
        assertDebtInvariant();
    }

    // AC-016-06: the minimum one cent short keeps the card BLOCKED
    @Test
    void minimumOneCentShort_keepsTheCardBlocked() {
        buy("30000.00", 1, day(2), CardStatus.ACTIVE);
        close(); // total 30000.00, minimum 3000.00
        pay("2999.99", day(33));
        assertThat(statusAt(day(41))).isEqualTo(CardStatus.BLOCKED);
        pay("0.01", day(42));
        assertThat(statusAt(day(43))).isEqualTo(CardStatus.ACTIVE);
        assertDebtInvariant();
    }

    // AC-016-05: installment k is billed in the (k-1)-th statement after the first, never twice
    @Test
    void installments_areBilledOncePerStatement_inOrder() {
        Purchase p = buy("1000.00", 3, day(1), CardStatus.ACTIVE);

        Statement s1 = close();
        Statement s2 = close();
        Statement s3 = close();
        Statement s4 = close();

        assertMoney(s1.charges(), "333.33");
        assertMoney(s2.charges(), "333.33");
        assertMoney(s3.charges(), "333.34");
        assertMoney(s4.charges(), "0.00");
        assertThat(p.rows()).extracting(InstallmentRow::statementNumber).containsExactly(1, 2, 3);
        assertThat(p.fullyBilled()).isTrue();
        assertDebtInvariant();
    }

    // AC-016-05: a purchase made after the closing date is billed in the next statement
    @Test
    void purchaseAfterTheClosingDate_isBilledInTheNextStatement() {
        Purchase before = buy("100.00", 1, day(29), CardStatus.ACTIVE);
        Purchase after = buy("200.00", 1, day(31), CardStatus.ACTIVE);

        Statement s1 = close();

        assertMoney(s1.charges(), "100.00");
        assertThat(before.fullyBilled()).isTrue();
        assertThat(after.fullyBilled()).isFalse();
        assertDebtInvariant();
        Statement s2 = close();
        assertMoney(s2.charges(), "200.00");
        assertDebtInvariant();
    }

    // AC-016-05: statements are created even with no activity (all zeros)
    @Test
    void statementWithoutActivity_isAllZeros() {
        Statement s1 = close();

        assertMoney(s1.charges(), "0.00");
        assertMoney(s1.totalBalance(), "0.00");
        assertMoney(s1.minimumPayment(), "0.00");
        assertThat(s1.lines()).isEmpty();
        assertThat(card.nextClosingAt()).isEqualTo(day(60));
        assertDebtInvariant();
    }

    // AC-016-06: paid in full before the due date -> no interest; a payment after the due date does not avoid it
    @Test
    void interest_onlyOnWhatIsUnpaidAtTheDueDate() {
        buy("10000.00", 1, day(1), CardStatus.ACTIVE);
        close();
        pay("2000.00", day(45)); // after the due date (day 40), before closing 2

        Statement s2 = close();

        assertMoney(s2.payments(), "2000.00");
        assertMoney(s2.interest(), "666.67"); // 10000.00 unpaid at the due date
        assertMoney(s2.totalBalance(), "8666.67");
        assertDebtInvariant();
    }

    // AC-016-06
    @Test
    void paidInFullBeforeTheDueDate_hasNoInterest() {
        buy("10000.00", 1, day(1), CardStatus.ACTIVE);
        close();
        pay("10000.00", day(35));

        Statement s2 = close();

        assertMoney(s2.interest(), "0.00");
        assertMoney(s2.totalBalance(), "0.00");
        assertMoney(s2.minimumPayment(), "0.00");
        assertThat(s2.lines()).extracting(StatementLine::type).containsExactly(StatementLine.Type.PAYMENT);
        assertThat(card.debt().amount()).isEqualByComparingTo("0.00");
        assertDebtInvariant();
    }

    // AC-016-03: exactly the available credit is accepted, one cent more is not
    @Test
    void purchase_exactlyTheAvailableCredit_isAccepted_oneCentMoreIsNot() {
        buy("499999.99", 1, day(1), CardStatus.ACTIVE);

        assertThatThrownBy(() -> card.registerPurchase(ars("0.02"), CardStatus.ACTIVE))
                .isInstanceOf(InsufficientCreditException.class);
        card.registerPurchase(ars("0.01"), CardStatus.ACTIVE);

        assertMoney(card.availableCredit(), "0.00");
        assertMoney(card.debt(), "500000.00");
    }

    // AC-016-03: blocked is checked before the credit
    @Test
    void blockedCard_rejectsWithBlocked_beforeInsufficientCredit() {
        assertThatThrownBy(() -> card.registerPurchase(ars("900000.00"), CardStatus.BLOCKED))
                .isInstanceOf(CardBlockedException.class);
    }

    // AC-016-06: availableCredit never below zero even when interest takes the debt above the limit
    @Test
    void availableCredit_isNeverNegative() {
        buy("500000.00", 1, day(1), CardStatus.ACTIVE);
        close();
        close(); // interest of 500000.00 unpaid: 33333.33 on top of the limit

        assertThat(card.debt().amount()).isGreaterThan(card.creditLimit().amount());
        assertMoney(card.availableCredit(), "0.00");
        assertDebtInvariant();
    }
}
