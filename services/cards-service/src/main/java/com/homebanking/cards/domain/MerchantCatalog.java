package com.homebanking.cards.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The fixed merchant catalog. Empty or with a repeated id → rejected, so the service does not start with it. */
public final class MerchantCatalog {

    private final Map<String, Merchant> byId = new LinkedHashMap<>();

    public MerchantCatalog(List<Merchant> merchants) {
        if (merchants == null || merchants.isEmpty()) {
            throw new IllegalArgumentException("cards configuration: the merchant list must not be empty");
        }
        for (Merchant merchant : merchants) {
            if (byId.putIfAbsent(merchant.id(), merchant) != null) {
                throw new IllegalArgumentException("cards configuration: repeated merchant id " + merchant.id());
            }
        }
    }

    public Optional<Merchant> find(String id) {
        return Optional.ofNullable(id == null ? null : byId.get(id));
    }

    /** Ordered by name. */
    public List<Merchant> all() {
        List<Merchant> list = new ArrayList<>(byId.values());
        list.sort(Comparator.comparing(Merchant::name).thenComparing(Merchant::id));
        return List.copyOf(list);
    }
}
