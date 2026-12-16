package com.homebanking.cards.adapter.in.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.homebanking.cards.domain.Statement;
import com.homebanking.cards.domain.StatementLine;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A closed statement; {@code lines} is {@code null} in the list and present in the detail. */
record StatementResponse(UUID cardId, int number, Instant periodStart, Instant closingAt, Instant dueAt,
                         String previousBalance, String payments, String interest, String charges,
                         String totalBalance, String minimumPayment,
                         @JsonInclude(JsonInclude.Include.NON_NULL) List<LineResponse> lines) {

    record LineResponse(String type, Instant date, String amount, UUID purchaseId, String merchantName,
                        String merchantCategory, Integer installmentNumber, Integer installments, UUID paymentId) {

        static LineResponse from(StatementLine l) {
            return new LineResponse(l.type().name(), l.date(), Amounts.plain(l.amount()), l.purchaseId(),
                    l.merchantName(), l.merchantCategory() == null ? null : l.merchantCategory().name(),
                    l.installmentNumber(), l.installments(), l.paymentId());
        }
    }

    static StatementResponse summary(Statement s) {
        return of(s, null);
    }

    static StatementResponse detail(Statement s) {
        return of(s, s.lines().stream().map(LineResponse::from).toList());
    }

    private static StatementResponse of(Statement s, List<LineResponse> lines) {
        return new StatementResponse(s.cardId(), s.number(), s.periodStart(), s.closingAt(), s.dueAt(),
                Amounts.plain(s.previousBalance()), Amounts.plain(s.payments()), Amounts.plain(s.interest()),
                Amounts.plain(s.charges()), Amounts.plain(s.totalBalance()), Amounts.plain(s.minimumPayment()),
                lines);
    }
}
