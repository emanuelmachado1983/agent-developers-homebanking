package com.homebanking.users.adapter.in.web;

import com.homebanking.users.application.port.in.LoginCommand;
import com.homebanking.users.application.port.in.LoginUseCase;
import com.homebanking.users.application.port.in.RegisterUserCommand;
import com.homebanking.users.application.port.in.RegisterUserUseCase;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Public endpoints: registration and login. */
@RestController
@RequestMapping(path = "/api/auth", produces = MediaType.APPLICATION_JSON_VALUE)
class AuthController {

    private final RegisterUserUseCase registerUserUseCase;
    private final LoginUseCase loginUseCase;

    AuthController(RegisterUserUseCase registerUserUseCase, LoginUseCase loginUseCase) {
        this.registerUserUseCase = registerUserUseCase;
        this.loginUseCase = loginUseCase;
    }

    @PostMapping(path = "/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    UserResponse register(@RequestBody RegisterRequest request) {
        return UserResponse.from(registerUserUseCase.register(
                new RegisterUserCommand(request.email(), request.fullName(), request.dni(), request.password())));
    }

    @PostMapping(path = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    LoginResponse login(@RequestBody LoginRequest request) {
        return LoginResponse.from(loginUseCase.login(new LoginCommand(request.email(), request.password())));
    }
}
