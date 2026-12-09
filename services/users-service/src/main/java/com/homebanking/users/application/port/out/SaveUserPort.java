package com.homebanking.users.application.port.out;

import com.homebanking.users.domain.User;

public interface SaveUserPort {

    /**
     * Inserts the user (flushed, so unique constraints are checked now).
     *
     * @throws com.homebanking.users.domain.EmailAlreadyExistsException if the email unique constraint fails
     * @throws com.homebanking.users.domain.DniAlreadyExistsException   if the DNI unique constraint fails
     */
    void insert(User user);
}
