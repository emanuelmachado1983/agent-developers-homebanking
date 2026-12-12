package com.homebanking.movements.adapter.out.persistence;

import com.homebanking.movements.application.port.out.MovementPort;
import com.homebanking.movements.domain.Currency;
import com.homebanking.movements.domain.EntryType;
import com.homebanking.movements.domain.Movement;
import com.homebanking.movements.domain.MovementCriteria;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Statement queries. The WHERE clause is built from the filters that are present only (named parameters, never
 * string concatenation of values); filtering, ordering and paging are done by the database.
 */
@Component
class MovementPersistenceAdapter implements MovementPort {

    private final SpringDataMovementRepository repository;
    private final EntityManager entityManager;

    MovementPersistenceAdapter(SpringDataMovementRepository repository, EntityManager entityManager) {
        this.repository = repository;
        this.entityManager = entityManager;
    }

    @Override
    public boolean saveIfAbsent(Movement movement) {
        if (repository.existsById(movement.entryId())) {
            return false;
        }
        repository.save(MovementJpaEntity.from(movement));
        return true;
    }

    @Override
    public Slice find(MovementCriteria criteria, int page, int size) {
        String where = where(criteria);
        TypedQuery<Long> count = entityManager.createQuery(
                "select count(m) from MovementJpaEntity m" + where, Long.class);
        bind(count, criteria);
        long total = count.getSingleResult();
        if (total == 0) {
            return new Slice(List.of(), 0);
        }
        TypedQuery<MovementJpaEntity> select = entityManager.createQuery(
                "select m from MovementJpaEntity m" + where + " order by m.recordedAt desc, m.entryId desc",
                MovementJpaEntity.class);
        bind(select, criteria);
        select.setFirstResult(Math.toIntExact((long) page * size));
        select.setMaxResults(size);
        return new Slice(select.getResultList().stream().map(MovementJpaEntity::toDomain).toList(), total);
    }

    @Override
    public List<TypeTotal> totals(MovementCriteria criteria) {
        Query query = entityManager.createQuery("select m.currency, m.entryType, sum(m.amount), count(m) "
                + "from MovementJpaEntity m" + where(criteria) + " group by m.currency, m.entryType");
        bind(query, criteria);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        return rows.stream()
                .map(r -> new TypeTotal(Currency.valueOf((String) r[0]), EntryType.valueOf((String) r[1]),
                        (BigDecimal) r[2], (Long) r[3]))
                .toList();
    }

    @Override
    public boolean existsForOwner(String accountNumber, UUID ownerId) {
        return repository.existsByAccountNumberAndOwnerId(accountNumber, ownerId);
    }

    private static String where(MovementCriteria c) {
        StringBuilder sb = new StringBuilder(" where m.ownerId = :ownerId");
        if (c.accountNumber() != null) {
            sb.append(" and m.accountNumber = :accountNumber");
        }
        if (c.from() != null) {
            sb.append(" and m.recordedAt >= :from");
        }
        if (c.to() != null) {
            sb.append(" and m.recordedAt < :to");
        }
        if (!c.entryTypes().isEmpty()) {
            sb.append(" and m.entryType in :entryTypes");
        }
        return sb.toString();
    }

    private static void bind(Query query, MovementCriteria c) {
        query.setParameter("ownerId", c.ownerId());
        if (c.accountNumber() != null) {
            query.setParameter("accountNumber", c.accountNumber());
        }
        if (c.from() != null) {
            query.setParameter("from", c.from());
        }
        if (c.to() != null) {
            query.setParameter("to", c.to());
        }
        if (!c.entryTypes().isEmpty()) {
            query.setParameter("entryTypes", c.entryTypes().stream().map(Enum::name).toList());
        }
    }
}
