package com.homebanking.cards.adapter.in.web;

import com.homebanking.cards.domain.Purchase;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** An item of the list of purchases: the purchase plus {@code billedInstallments}. */
record PurchaseListItemResponse(UUID id, String merchantId, String merchantName, String merchantCategory,
                                String amount, int installments, Instant createdAt,
                                List<PurchaseResponse.InstallmentRowResponse> installmentRows,
                                int billedInstallments) {

    static PurchaseListItemResponse from(Purchase p) {
        return new PurchaseListItemResponse(p.id(), p.merchantId(), p.merchantName(), p.merchantCategory().name(),
                Amounts.plain(p.amount()), p.installments(), p.createdAt(),
                p.rows().stream().map(PurchaseResponse.InstallmentRowResponse::from).toList(),
                p.billedInstallments());
    }
}
