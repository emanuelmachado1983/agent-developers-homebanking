package com.homebanking.users.application.service;

import com.homebanking.users.application.port.in.GetUserUseCase;
import com.homebanking.users.application.port.out.LoadUserPort;
import com.homebanking.users.domain.User;
import com.homebanking.users.domain.UserNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
class GetUserService implements GetUserUseCase {

    private final LoadUserPort loadUserPort;

    GetUserService(LoadUserPort loadUserPort) {
        this.loadUserPort = loadUserPort;
    }

    @Override
    @Transactional(readOnly = true)
    public User getById(UUID userId) {
        return loadUserPort.findById(userId).orElseThrow(UserNotFoundException::new);
    }
}
