package com.homebanking.users.adapter.out.persistence;

import com.homebanking.users.application.port.out.LoadUserPort;
import com.homebanking.users.application.port.out.SaveUserPort;
import com.homebanking.users.domain.DniAlreadyExistsException;
import com.homebanking.users.domain.EmailAlreadyExistsException;
import com.homebanking.users.domain.User;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Maps {@link User} to/from {@link UserJpaEntity}. A unique-constraint race (two concurrent registrations) is turned
 * into the same domain exceptions as the pre-check. The driver's message contains the duplicated value, so it is never
 * logged or propagated.
 */
@Component
class UserPersistenceAdapter implements LoadUserPort, SaveUserPort {

    private final SpringDataUserRepository repository;

    UserPersistenceAdapter(SpringDataUserRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<User> findById(UUID id) {
        return repository.findById(id).map(UserPersistenceAdapter::toDomain);
    }

    @Override
    public Optional<User> findByEmail(String normalizedEmail) {
        return repository.findByEmail(normalizedEmail).map(UserPersistenceAdapter::toDomain);
    }

    @Override
    public boolean existsByEmail(String normalizedEmail) {
        return repository.existsByEmail(normalizedEmail);
    }

    @Override
    public boolean existsByDni(String dni) {
        return repository.existsByDni(dni);
    }

    @Override
    public void insert(User user) {
        try {
            repository.saveAndFlush(new UserJpaEntity(user.id(), user.email(), user.fullName(), user.dni(),
                    user.passwordHash(), user.registeredAt()));
        } catch (DataIntegrityViolationException e) {
            String message = String.valueOf(e.getMostSpecificCause().getMessage()).toLowerCase(Locale.ROOT);
            if (message.contains(UserJpaEntity.UK_EMAIL)) {
                throw new EmailAlreadyExistsException();
            }
            if (message.contains(UserJpaEntity.UK_DNI)) {
                throw new DniAlreadyExistsException();
            }
            throw new IllegalStateException("Could not insert user " + user.id());
        }
    }

    private static User toDomain(UserJpaEntity entity) {
        return User.restore(entity.getId(), entity.getEmail(), entity.getFullName(), entity.getDni(),
                entity.getPasswordHash(), entity.getRegisteredAt());
    }
}
