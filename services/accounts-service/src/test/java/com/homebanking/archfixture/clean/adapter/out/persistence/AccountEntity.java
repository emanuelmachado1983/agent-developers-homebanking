package com.homebanking.archfixture.clean.adapter.out.persistence;

@jakarta.persistence.Entity
public class AccountEntity implements com.homebanking.archfixture.clean.application.port.out.LoadAccountPort {
    @jakarta.persistence.Id
    Long id;

    @Override
    public com.homebanking.archfixture.clean.domain.Account load(String number) {
        return new com.homebanking.archfixture.clean.domain.Account();
    }
}
