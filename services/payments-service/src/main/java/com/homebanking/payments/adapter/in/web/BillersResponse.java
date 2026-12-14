package com.homebanking.payments.adapter.in.web;

import com.homebanking.payments.domain.Biller;

import java.util.List;

/** The catalog, as the form needs it. */
record BillersResponse(List<BillerItem> billers) {

    record BillerItem(String id, String name, String category, String currency, String referencePattern) {
    }

    static BillersResponse from(List<Biller> billers) {
        return new BillersResponse(billers.stream()
                .map(b -> new BillerItem(b.id(), b.name(), b.category().name(), b.currency().name(),
                        b.referencePattern()))
                .toList());
    }
}
