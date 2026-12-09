package com.homebanking.users.adapter.in.web;

import com.homebanking.users.application.port.in.GetUserUseCase;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Protected endpoints: the user is the {@code X-User-Id} header set by the gateway. */
@RestController
@RequestMapping(path = "/api/users", produces = MediaType.APPLICATION_JSON_VALUE)
class UserController {

    static final String USER_ID_HEADER = "X-User-Id";

    private final GetUserUseCase getUserUseCase;

    UserController(GetUserUseCase getUserUseCase) {
        this.getUserUseCase = getUserUseCase;
    }

    @GetMapping("/me")
    UserResponse me(@RequestHeader(name = USER_ID_HEADER, required = false) String userId) {
        return UserResponse.from(getUserUseCase.getById(parseUserId(userId)));
    }

    /** Missing, blank or not a UUID → 401 (the gateway always sends the token's {@code sub}, a UUID). */
    private static UUID parseUserId(String header) {
        if (header == null || header.isBlank()) {
            throw new MissingUserIdException();
        }
        try {
            return UUID.fromString(header.strip());
        } catch (IllegalArgumentException e) {
            throw new MissingUserIdException();
        }
    }
}
