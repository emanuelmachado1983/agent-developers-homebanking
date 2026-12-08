package com.homebanking.archfixture.clean.application.service;

@org.springframework.stereotype.Service
public class AccountService {
    com.homebanking.archfixture.clean.application.port.out.LoadAccountPort port;

    @org.springframework.transaction.annotation.Transactional
    public void run() {
    }
}
