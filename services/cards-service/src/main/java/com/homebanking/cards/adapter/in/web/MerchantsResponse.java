package com.homebanking.cards.adapter.in.web;

import com.homebanking.cards.domain.Merchant;

import java.util.List;

/** The merchant catalog, ordered by name. */
record MerchantsResponse(List<MerchantResponse> merchants) {

    record MerchantResponse(String id, String name, String category) {
    }

    static MerchantsResponse from(List<Merchant> merchants) {
        return new MerchantsResponse(merchants.stream()
                .map(m -> new MerchantResponse(m.id(), m.name(), m.category().name())).toList());
    }
}
