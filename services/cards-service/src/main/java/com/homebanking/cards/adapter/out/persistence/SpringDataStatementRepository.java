package com.homebanking.cards.adapter.out.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface SpringDataStatementRepository extends JpaRepository<StatementJpaEntity, UUID> {

    Optional<StatementJpaEntity> findByCardIdAndNumber(UUID cardId, int number);

    /** The statement with the highest number among those already due. */
    List<StatementJpaEntity> findByCardIdAndDueAtLessThanEqualOrderByNumberDesc(UUID cardId, Instant now,
                                                                                 Pageable pageable);

    Page<StatementJpaEntity> findByCardId(UUID cardId, Pageable pageable);
}
