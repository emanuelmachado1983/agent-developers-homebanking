package com.homebanking.users.application.service;

import com.homebanking.users.application.port.in.RegisterUserCommand;
import com.homebanking.users.application.port.in.RegisterUserUseCase;
import com.homebanking.users.application.port.out.LoadUserPort;
import com.homebanking.users.application.port.out.PasswordHasher;
import com.homebanking.users.application.port.out.SaveUserPort;
import com.homebanking.users.application.port.out.UserEventPublisher;
import com.homebanking.users.domain.DniAlreadyExistsException;
import com.homebanking.users.domain.EmailAlreadyExistsException;
import com.homebanking.users.domain.FieldViolation;
import com.homebanking.users.domain.PasswordPolicy;
import com.homebanking.users.domain.User;
import com.homebanking.users.domain.ValidationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
class RegisterUserService implements RegisterUserUseCase {

    private static final Logger log = LoggerFactory.getLogger(RegisterUserService.class);

    private final LoadUserPort loadUserPort;
    private final SaveUserPort saveUserPort;
    private final PasswordHasher passwordHasher;
    private final UserEventPublisher eventPublisher;
    private final Clock clock;

    RegisterUserService(LoadUserPort loadUserPort, SaveUserPort saveUserPort, PasswordHasher passwordHasher,
                        UserEventPublisher eventPublisher, Clock clock) {
        this.loadUserPort = loadUserPort;
        this.saveUserPort = saveUserPort;
        this.passwordHasher = passwordHasher;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Override
    @Transactional
    public User register(RegisterUserCommand command) {
        List<FieldViolation> violations =
                new ArrayList<>(User.validate(command.email(), command.fullName(), command.dni()));
        PasswordPolicy.check(command.password()).ifPresent(violations::add);
        if (!violations.isEmpty()) {
            throw new ValidationException(violations);
        }

        String email = User.normalizeEmail(command.email());
        if (loadUserPort.existsByEmail(email)) {
            throw new EmailAlreadyExistsException();
        }
        if (loadUserPort.existsByDni(command.dni())) {
            throw new DniAlreadyExistsException();
        }

        User user = User.register(UUID.randomUUID(), email, command.fullName(), command.dni(),
                passwordHasher.hash(command.password()),
                // millisecond precision: the value returned now is the same one read back from the DB later
                clock.instant().truncatedTo(ChronoUnit.MILLIS));
        saveUserPort.insert(user);
        eventPublisher.userRegistered(user);
        log.info("User registered userId={}", user.id());
        return user;
    }
}
