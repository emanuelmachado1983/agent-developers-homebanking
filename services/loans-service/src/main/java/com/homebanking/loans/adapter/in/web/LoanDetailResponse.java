package com.homebanking.loans.adapter.in.web;

import com.homebanking.loans.domain.Loan;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A loan with its whole schedule. Amounts and the rate are strings with exactly 2 decimals. */
record LoanDetailResponse(UUID id, String accountNumber, String currency, String amount, int termMonths,
                          String annualRate, String installmentAmount, String totalInterest, String totalAmount,
                          String status, String failureReason, Instant createdAt, Instant disbursedAt,
                          Instant paidOffAt, Instant updatedAt, int paidInstallments, String outstandingPrincipal,
                          InstallmentResponse nextInstallment, List<InstallmentResponse> installments) {

    static LoanDetailResponse from(Loan l, Instant now) {
        return new LoanDetailResponse(l.id(), l.accountNumber(), l.currency().name(), Amounts.plain(l.principal()),
                l.termMonths(), Amounts.plain(l.annualRate()), Amounts.plain(l.installmentAmount()),
                Amounts.plain(l.totalInterest()), Amounts.plain(l.totalAmount()), l.status().name(),
                l.failureReason(), l.createdAt(), l.disbursedAt(), l.paidOffAt(), l.updatedAt(),
                l.paidInstallments(), Amounts.plain(l.outstandingPrincipal()),
                l.nextInstallment().map(i -> InstallmentResponse.from(i, now)).orElse(null),
                l.installments().stream().map(i -> InstallmentResponse.from(i, now)).toList());
    }
}
