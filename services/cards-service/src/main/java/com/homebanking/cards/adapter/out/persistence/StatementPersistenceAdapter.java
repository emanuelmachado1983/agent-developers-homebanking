package com.homebanking.cards.adapter.out.persistence;

import com.homebanking.cards.application.port.in.PageResult;
import com.homebanking.cards.application.port.out.StatementPort;
import com.homebanking.cards.domain.Statement;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Component
class StatementPersistenceAdapter implements StatementPort {

    private final SpringDataStatementRepository repository;

    StatementPersistenceAdapter(SpringDataStatementRepository repository) {
        this.repository = repository;
    }

    @Override
    public Statement save(Statement statement) {
        return repository.save(StatementJpaEntity.from(statement)).toDomain();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Statement> findByCardAndNumber(UUID cardId, int number) {
        return repository.findByCardIdAndNumber(cardId, number).map(StatementJpaEntity::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Statement> findLatestDueAtOrBefore(UUID cardId, Instant now) {
        return repository.findByCardIdAndDueAtLessThanEqualOrderByNumberDesc(cardId, now, PageRequest.of(0, 1))
                .stream().findFirst().map(StatementJpaEntity::toDomainWithoutLines);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResult<Statement> findByCard(UUID cardId, int page, int size) {
        Page<StatementJpaEntity> result = repository.findByCardId(cardId,
                PageRequest.of(page, size, Sort.by(Sort.Order.desc("number"))));
        return new PageResult<>(result.getContent().stream().map(StatementJpaEntity::toDomainWithoutLines).toList(),
                page, size, result.getTotalElements(), result.getTotalPages());
    }
}
