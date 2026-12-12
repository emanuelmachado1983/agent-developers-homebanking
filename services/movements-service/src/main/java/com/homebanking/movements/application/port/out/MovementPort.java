package com.homebanking.movements.application.port.out;

import com.homebanking.movements.domain.Currency;
import com.homebanking.movements.domain.EntryType;
import com.homebanking.movements.domain.Movement;
import com.homebanking.movements.domain.MovementCriteria;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface MovementPort {

    /** Sum and count of the filtered movements of one currency and entry type. */
    record TypeTotal(Currency currency, EntryType entryType, BigDecimal sum, long count) {
    }

    /** One page of movements and the total number of rows that match. */
    record Slice(List<Movement> content, long totalElements) {
    }

    /** @return {@code true} if stored, {@code false} if that entryId already exists (nothing changes) */
    boolean saveIfAbsent(Movement movement);

    /** Filtering and paging happen in the database: newest first, ties broken by entryId (deterministic). */
    Slice find(MovementCriteria criteria, int page, int size);

    List<TypeTotal> totals(MovementCriteria criteria);

    /** @return {@code true} if the owner has at least one movement on that account */
    boolean existsForOwner(String accountNumber, UUID ownerId);
}
