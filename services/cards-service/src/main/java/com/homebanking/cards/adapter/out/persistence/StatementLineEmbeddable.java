package com.homebanking.cards.adapter.out.persistence;

import com.homebanking.cards.domain.MerchantCategory;
import com.homebanking.cards.domain.Money;
import com.homebanking.cards.domain.StatementLine;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One frozen line of a statement (table {@code statement_line}, ordered by {@code line_order}). */
@Embeddable
class StatementLineEmbeddable {

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 12)
    private StatementLine.Type type;

    @Column(name = "line_date", nullable = false)
    private Instant date;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "purchase_id")
    private UUID purchaseId;

    @Column(name = "merchant_name", length = 60)
    private String merchantName;

    @Enumerated(EnumType.STRING)
    @Column(name = "merchant_category", length = 20)
    private MerchantCategory merchantCategory;

    @Column(name = "installment_number")
    private Integer installmentNumber;

    @Column(name = "installments")
    private Integer installments;

    @Column(name = "payment_id")
    private UUID paymentId;

    protected StatementLineEmbeddable() {
    }

    static StatementLineEmbeddable from(StatementLine line) {
        StatementLineEmbeddable e = new StatementLineEmbeddable();
        e.type = line.type();
        e.date = line.date();
        e.amount = line.amount().amount();
        e.purchaseId = line.purchaseId();
        e.merchantName = line.merchantName();
        e.merchantCategory = line.merchantCategory();
        e.installmentNumber = line.installmentNumber();
        e.installments = line.installments();
        e.paymentId = line.paymentId();
        return e;
    }

    StatementLine toDomain() {
        return new StatementLine(type, date, Money.ars(amount), purchaseId, merchantName, merchantCategory,
                installmentNumber, installments, paymentId);
    }
}
