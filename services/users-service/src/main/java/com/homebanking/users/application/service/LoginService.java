package com.homebanking.users.application.service;

import com.homebanking.users.application.port.in.LoginCommand;
import com.homebanking.users.application.port.in.LoginUseCase;
import com.homebanking.users.application.port.out.LoadUserPort;
import com.homebanking.users.application.port.out.PasswordHasher;
import com.homebanking.users.application.port.out.TokenIssuer;
import com.homebanking.users.domain.AccessToken;
import com.homebanking.users.domain.FieldViolation;
import com.homebanking.users.domain.InvalidCredentialsException;
import com.homebanking.users.domain.PasswordPolicy;
import com.homebanking.users.domain.User;
import com.homebanking.users.domain.ValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Login without revealing whether the email exists: an unknown email still runs BCrypt (against a dummy hash) and
 * fails with the same {@link InvalidCredentialsException} as a wrong password. A password over 72 characters or 72
 * UTF-8 bytes can never have been registered and never reaches BCrypt with its real value (D-001-02): it follows the
 * same path as an unknown email (lookup + one BCrypt run against the dummy hash) and fails the same way.
 */
@Service
class LoginService implements LoginUseCase {

    /** Compared against the dummy hash instead of an oversized password: only spends the same BCrypt time. */
    private static final String OVERSIZED_PASSWORD_PLACEHOLDER = "oversized-password-placeholder";

    private final LoadUserPort loadUserPort;
    private final PasswordHasher passwordHasher;
    private final TokenIssuer tokenIssuer;

    LoginService(LoadUserPort loadUserPort, PasswordHasher passwordHasher, TokenIssuer tokenIssuer) {
        this.loadUserPort = loadUserPort;
        this.passwordHasher = passwordHasher;
        this.tokenIssuer = tokenIssuer;
    }

    @Override
    @Transactional(readOnly = true)
    public AccessToken login(LoginCommand command) {
        List<FieldViolation> violations = new ArrayList<>();
        if (command.email() == null || command.email().isBlank()) {
            violations.add(new FieldViolation("email", "must not be blank"));
        }
        if (command.password() == null || command.password().isEmpty()) {
            violations.add(new FieldViolation("password", "must not be blank"));
        }
        if (!violations.isEmpty()) {
            throw new ValidationException(violations);
        }

        boolean oversized = PasswordPolicy.exceedsMaxLength(command.password());
        Optional<User> user = loadUserPort.findByEmail(User.normalizeEmail(command.email()));
        if (user.isEmpty() || oversized) {
            passwordHasher.matchAgainstDummy(oversized ? OVERSIZED_PASSWORD_PLACEHOLDER : command.password());
            throw new InvalidCredentialsException();
        }
        if (!passwordHasher.matches(command.password(), user.get().passwordHash())) {
            throw new InvalidCredentialsException();
        }
        return tokenIssuer.issueFor(user.get().id());
    }
}
