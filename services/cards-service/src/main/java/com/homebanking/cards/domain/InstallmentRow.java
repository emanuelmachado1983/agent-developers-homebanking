package com.homebanking.cards.domain;

/** One installment of a purchase; {@code statementNumber} is {@code null} until it is billed. */
public record InstallmentRow(int number, Money amount, Integer statementNumber) {

    public boolean isBilled() {
        return statementNumber != null;
    }
}
