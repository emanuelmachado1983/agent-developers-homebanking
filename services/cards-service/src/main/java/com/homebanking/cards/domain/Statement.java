package com.homebanking.cards.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A closed statement (frozen, D-016-03/04). {@code totalBalance = previousBalance - payments + interest + charges}.
 * Use {@link #close} to build one.
 */
public final class Statement {

    private final UUID cardId;
    private final int number;
    private final Instant periodStart;
    private final Instant closingAt;
    private final Instant dueAt;
    private final Money previousBalance;
    private final Money payments;
    private final Money interest;
    private final Money charges;
    private final Money totalBalance;
    private final Money minimumPayment;
    private final List<StatementLine> lines;

    private Statement(UUID cardId, int number, Instant periodStart, Instant closingAt, Instant dueAt,
                      Money previousBalance, Money payments, Money interest, Money charges, Money totalBalance,
                      Money minimumPayment, List<StatementLine> lines) {
        this.cardId = Objects.requireNonNull(cardId);
        this.number = number;
        this.periodStart = Objects.requireNonNull(periodStart);
        this.closingAt = Objects.requireNonNull(closingAt);
        this.dueAt = Objects.requireNonNull(dueAt);
        this.previousBalance = Objects.requireNonNull(previousBalance);
        this.payments = Objects.requireNonNull(payments);
        this.interest = Objects.requireNonNull(interest);
        this.charges = Objects.requireNonNull(charges);
        this.totalBalance = Objects.requireNonNull(totalBalance);
        this.minimumPayment = Objects.requireNonNull(minimumPayment);
        this.lines = List.copyOf(lines);
    }

    /** Rebuilds a stored statement (persistence adapter). */
    public static Statement restore(UUID cardId, int number, Instant periodStart, Instant closingAt, Instant dueAt,
                                    Money previousBalance, Money payments, Money interest, Money charges,
                                    Money totalBalance, Money minimumPayment, List<StatementLine> lines) {
        return new Statement(cardId, number, periodStart, closingAt, dueAt, previousBalance, payments, interest,
                charges, totalBalance, minimumPayment, lines);
    }

    /**
     * Closes the next statement of the card, with the closing date the card holds ({@code nextClosingAt}, which may be
     * in the past when the job is catching up). Bills one installment of every purchase made up to the closing date
     * that still has unbilled ones (the purchases passed are changed; the caller saves them), freezes the lines and
     * computes interest and minimum. The card itself is not changed here ({@link Card#onStatementClosed}).
     *
     * @param previous                the last closed statement, or {@code null} for the first one
     * @param unbilledPurchases       purchases of the card with unbilled installments
     * @param paymentsInPeriod        COMPLETED payments with {@code createdAt} in {@code (periodStart, closingAt]}
     * @param paidInPreviousDueWindow Σ COMPLETED payments with {@code createdAt} in
     *                                {@code (previous.closingAt, previous.dueAt]} (zero for the first statement)
     */
    public static Statement close(CardPolicy policy, Card card, Statement previous,
                                  List<Purchase> unbilledPurchases, List<CardPayment> paymentsInPeriod,
                                  Money paidInPreviousDueWindow) {
        int number = card.statementsClosed() + 1;
        Instant closingAt = card.nextClosingAt();
        Instant periodStart = previous == null ? card.issuedAt() : previous.closingAt();
        Money previousBalance = previous == null ? Money.zero(Currency.ARS) : previous.totalBalance();
        Money interest = previous == null ? Money.zero(Currency.ARS)
                : policy.interest(previous.totalBalance().minusFloorZero(paidInPreviousDueWindow));

        List<StatementLine> lines = new ArrayList<>();
        Money charges = Money.zero(Currency.ARS);
        for (Purchase purchase : unbilledPurchases) {
            if (purchase.createdAt().isAfter(closingAt) || purchase.fullyBilled()) {
                continue; // made after this closing date: billed in a later statement
            }
            InstallmentRow billed = purchase.billNext(number);
            charges = charges.plus(billed.amount());
            lines.add(StatementLine.installment(purchase, billed));
        }
        Money payments = Money.zero(Currency.ARS);
        for (CardPayment payment : paymentsInPeriod) {
            payments = payments.plus(payment.amount());
            lines.add(StatementLine.payment(payment));
        }
        if (interest.isPositive()) {
            lines.add(StatementLine.interest(closingAt, interest));
        }
        lines.sort(Comparator.comparing(StatementLine::date).thenComparing(StatementLine::type));

        Money total = previousBalance.minusFloorZero(payments).plus(interest).plus(charges);
        return new Statement(card.id(), number, periodStart, closingAt, policy.dueAt(closingAt), previousBalance,
                payments, interest, charges, total, policy.minimumPayment(total), lines);
    }

    public UUID cardId() {
        return cardId;
    }

    public int number() {
        return number;
    }

    public Instant periodStart() {
        return periodStart;
    }

    public Instant closingAt() {
        return closingAt;
    }

    public Instant dueAt() {
        return dueAt;
    }

    public Money previousBalance() {
        return previousBalance;
    }

    public Money payments() {
        return payments;
    }

    public Money interest() {
        return interest;
    }

    public Money charges() {
        return charges;
    }

    public Money totalBalance() {
        return totalBalance;
    }

    public Money minimumPayment() {
        return minimumPayment;
    }

    public List<StatementLine> lines() {
        return lines;
    }
}
