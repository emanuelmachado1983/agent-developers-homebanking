package com.homebanking.cards.application.port.out;

import com.homebanking.cards.application.port.in.PageResult;
import com.homebanking.cards.domain.Statement;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface StatementPort {

    Statement save(Statement statement);

    Optional<Statement> findByCardAndNumber(UUID cardId, int number);

    /** The statement with the highest number whose {@code dueAt <= now}. */
    Optional<Statement> findLatestDueAtOrBefore(UUID cardId, Instant now);

    /** The card's statements, newest first (lines not needed). */
    PageResult<Statement> findByCard(UUID cardId, int page, int size);
}
