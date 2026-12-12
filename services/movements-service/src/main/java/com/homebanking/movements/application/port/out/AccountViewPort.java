package com.homebanking.movements.application.port.out;

import com.homebanking.movements.domain.AccountView;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AccountViewPort {

    /** @return {@code true} if stored, {@code false} if (accountNumber, ownerId) already exists (nothing changes) */
    boolean saveIfAbsent(AccountView account);

    boolean exists(String accountNumber, UUID ownerId);

    List<AccountView> find(UUID ownerId, Collection<String> accountNumbers);
}
