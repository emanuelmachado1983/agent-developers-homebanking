package com.homebanking.loans.adapter.in.web;

import com.homebanking.loans.domain.Loan;

import java.time.Instant;
import java.util.UUID;

/** A loan of the list: the fields of the detail without the schedule. */
record LoanSummaryResponse(UUID id, String accountNumber, String currency, String amount, int termMonths,
                           String annualRate, String installmentAmount, String totalInterest, String totalAmount,
                           String status, String failureReason, Instant createdAt, Instant disbursedAt,
                           Instant paidOffAt, Instant updatedAt, int paidInstallments, String outstandingPrincipal,
                           InstallmentResponse nextInstallment) {

    static LoanSummaryResponse from(Loan l, Instant now) {
        return new LoanSummaryResponse(l.id(), l.accountNumber(), l.currency().name(), Amounts.plain(l.principal()),
                l.termMonths(), Amounts.plain(l.annualRate()), Amounts.plain(l.installmentAmount()),
                Amounts.plain(l.totalInterest()), Amounts.plain(l.totalAmount()), l.status().name(),
                l.failureReason(), l.createdAt(), l.disbursedAt(), l.paidOffAt(), l.updatedAt(),
                l.paidInstallments(), Amounts.plain(l.outstandingPrincipal()),
                l.nextInstallment().map(i -> InstallmentResponse.from(i, now)).orElse(null));
    }
}
