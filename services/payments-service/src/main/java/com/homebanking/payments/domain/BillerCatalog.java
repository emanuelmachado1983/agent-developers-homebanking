package com.homebanking.payments.domain;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The fixed catalog of billers (D-012-01). Never empty, ids unique. */
public final class BillerCatalog {

    private final List<Biller> billers;

    /** @throws IllegalArgumentException if the list is empty or an id is repeated */
    public BillerCatalog(List<Biller> billers) {
        if (billers == null || billers.isEmpty()) {
            throw new IllegalArgumentException("the biller catalog must not be empty");
        }
        Set<String> ids = new HashSet<>();
        for (Biller biller : billers) {
            if (!ids.add(biller.id())) {
                throw new IllegalArgumentException("biller id repeated: " + biller.id());
            }
        }
        this.billers = List.copyOf(billers);
    }

    public Optional<Biller> find(String id) {
        return billers.stream().filter(b -> b.id().equals(id)).findFirst();
    }

    /** Ordered by name (then id, so the order is deterministic). */
    public List<Biller> all() {
        return billers.stream().sorted(Comparator.comparing(Biller::name).thenComparing(Biller::id)).toList();
    }
}
