package com.homebanking.users.application.port.out;

import com.homebanking.users.domain.AccessToken;

import java.util.UUID;

/** Issues signed access tokens whose subject is the user id (no personal data). */
public interface TokenIssuer {

    AccessToken issueFor(UUID userId);
}
