package com.homebanking.loans.adapter.in.web;

import com.homebanking.loans.domain.Installment;

import java.time.Instant;

/** One installment of the schedule as the owner sees it. {@code status} is the domain status. */
record InstallmentResponse(int number, String amount, String principal, String interest, String balanceAfter,
                           Instant dueAt, String status, boolean overdue, int attempts, String lastFailureReason,
                           Instant paidAt) {

    static InstallmentResponse from(Installment i, Instant now) {
        return new InstallmentResponse(i.number(), Amounts.plain(i.amount()), Amounts.plain(i.principal()),
                Amounts.plain(i.interest()), Amounts.plain(i.balanceAfter()), i.dueAt(), i.status().name(),
                i.isOverdueAt(now), i.attempts(), i.lastFailureReason(), i.paidAt());
    }
}
