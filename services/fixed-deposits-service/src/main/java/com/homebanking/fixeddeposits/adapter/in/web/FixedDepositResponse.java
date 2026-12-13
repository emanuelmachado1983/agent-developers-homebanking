package com.homebanking.fixeddeposits.adapter.in.web;

import com.homebanking.fixeddeposits.domain.FixedDeposit;
import com.homebanking.fixeddeposits.domain.Money;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A deposit as the owner sees it. Amounts and the rate are strings with exactly 2 decimals; nulls where not reached. */
record FixedDepositResponse(UUID id, String accountNumber, String currency, String amount, int termDays,
                            String annualRate, String interest, String payoutAmount, String status,
                            String failureReason, Instant createdAt, Instant constitutedAt, Instant maturesAt,
                            Instant paidAt, Instant updatedAt) {

    static FixedDepositResponse from(FixedDeposit d) {
        return new FixedDepositResponse(d.id(), d.accountNumber(), d.currency().name(), plain(d.principal().amount()),
                d.termDays(), plain(d.annualRate()), plain(d.interest().amount()), plain(d.payoutAmount().amount()),
                d.status().name(), d.failureReason(), d.createdAt(), d.constitutedAt(), d.maturesAt(), d.paidAt(),
                d.updatedAt());
    }

    static String plain(BigDecimal value) {
        return value.setScale(Money.SCALE, Money.ROUNDING).toPlainString();
    }
}
