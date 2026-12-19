package com.homebanking.cards.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * A frozen line of a statement. {@code INSTALLMENT}: purchase, merchant and installment fields; {@code PAYMENT}:
 * paymentId; {@code INTEREST}: only date and amount (the closing date). The unused fields are {@code null}.
 */
public record StatementLine(Type type, Instant date, Money amount, UUID purchaseId, String merchantName,
                            MerchantCategory merchantCategory, Integer installmentNumber, Integer installments,
                            UUID paymentId) {

    /** Declaration order is the tie-break of lines with the same date. */
    public enum Type {
        INSTALLMENT,
        PAYMENT,
        INTEREST
    }

    public static StatementLine installment(Purchase purchase, InstallmentRow row) {
        return new StatementLine(Type.INSTALLMENT, purchase.createdAt(), row.amount(), purchase.id(),
                purchase.merchantName(), purchase.merchantCategory(), row.number(), purchase.installments(), null);
    }

    public static StatementLine payment(CardPayment payment) {
        return new StatementLine(Type.PAYMENT, payment.createdAt(), payment.amount(), null, null, null, null, null,
                payment.id());
    }

    public static StatementLine interest(Instant closingAt, Money amount) {
        return new StatementLine(Type.INTEREST, closingAt, amount, null, null, null, null, null, null);
    }
}
