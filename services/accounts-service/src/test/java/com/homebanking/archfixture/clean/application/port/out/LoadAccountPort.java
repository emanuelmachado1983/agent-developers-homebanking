package com.homebanking.archfixture.clean.application.port.out;

public interface LoadAccountPort {
    com.homebanking.archfixture.clean.domain.Account load(String number);
}
