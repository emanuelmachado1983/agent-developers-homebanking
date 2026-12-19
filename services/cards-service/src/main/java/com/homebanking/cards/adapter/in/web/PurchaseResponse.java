package com.homebanking.cards.adapter.in.web;

import com.homebanking.cards.domain.InstallmentRow;
import com.homebanking.cards.domain.Purchase;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A purchase with its installments (body of the 201). */
record PurchaseResponse(UUID id, String merchantId, String merchantName, String merchantCategory, String amount,
                        int installments, Instant createdAt, List<InstallmentRowResponse> installmentRows) {

    record InstallmentRowResponse(int number, String amount, Integer statementNumber) {

        static InstallmentRowResponse from(InstallmentRow row) {
            return new InstallmentRowResponse(row.number(), Amounts.plain(row.amount()), row.statementNumber());
        }
    }

    static PurchaseResponse from(Purchase p) {
        return new PurchaseResponse(p.id(), p.merchantId(), p.merchantName(), p.merchantCategory().name(),
                Amounts.plain(p.amount()), p.installments(), p.createdAt(),
                p.rows().stream().map(InstallmentRowResponse::from).toList());
    }
}
