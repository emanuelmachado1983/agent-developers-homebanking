package com.homebanking.cards.application.port.out;

import com.homebanking.cards.application.port.in.PageResult;
import com.homebanking.cards.domain.Purchase;

import java.util.List;
import java.util.UUID;

public interface PurchasePort {

    Purchase save(Purchase purchase);

    void saveAll(List<Purchase> purchases);

    /** The card's purchases that still have unbilled installments. */
    List<Purchase> findWithUnbilledInstallments(UUID cardId);

    /** The card's purchases, newest first (deterministic tiebreak). */
    PageResult<Purchase> findByCard(UUID cardId, int page, int size);
}
