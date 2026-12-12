package com.homebanking.movements.adapter.out.persistence;

import com.homebanking.movements.domain.AccountView;
import com.homebanking.movements.domain.Currency;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Table;

import java.time.Instant;

/** An account as announced by {@code AccountOpened.v1}. */
@Entity
@Table(name = "account_view")
class AccountViewJpaEntity {

    @EmbeddedId
    private AccountViewId id;

    @Column(name = "type", nullable = false, length = 50)
    private String type;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "opened_at", nullable = false)
    private Instant openedAt;

    protected AccountViewJpaEntity() {
    }

    static AccountViewJpaEntity from(AccountView account) {
        AccountViewJpaEntity entity = new AccountViewJpaEntity();
        entity.id = new AccountViewId(account.accountNumber(), account.ownerId());
        entity.type = account.type();
        entity.currency = account.currency().name();
        entity.openedAt = account.openedAt();
        return entity;
    }

    AccountView toDomain() {
        return new AccountView(id.accountNumber(), id.ownerId(), type, Currency.valueOf(currency), openedAt);
    }
}
