package com.homebanking.users.application.port.out;

import com.homebanking.users.domain.User;

import java.util.Optional;
import java.util.UUID;

public interface LoadUserPort {

    Optional<User> findById(UUID id);

    /** @param normalizedEmail already lowercased */
    Optional<User> findByEmail(String normalizedEmail);

    /** @param normalizedEmail already lowercased */
    boolean existsByEmail(String normalizedEmail);

    boolean existsByDni(String dni);
}
