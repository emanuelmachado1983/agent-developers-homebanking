package com.homebanking.cards.adapter.out.persistence;

import com.homebanking.cards.domain.InstallmentRow;
import com.homebanking.cards.domain.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.math.BigDecimal;

/** One installment of a purchase (table {@code purchase_installment}, keyed by purchase and installment number). */
@Embeddable
class InstallmentEmbeddable {

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "statement_number")
    private Integer statementNumber;

    protected InstallmentEmbeddable() {
    }

    static InstallmentEmbeddable from(InstallmentRow row) {
        InstallmentEmbeddable e = new InstallmentEmbeddable();
        e.amount = row.amount().amount();
        e.statementNumber = row.statementNumber();
        return e;
    }

    InstallmentRow toDomain(int number) {
        return new InstallmentRow(number, Money.ars(amount), statementNumber);
    }
}
