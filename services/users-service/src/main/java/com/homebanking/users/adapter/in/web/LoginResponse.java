package com.homebanking.users.adapter.in.web;

import com.homebanking.users.domain.AccessToken;

/** {@code { accessToken, tokenType: "Bearer", expiresIn }} ({@code expiresIn} in seconds). */
record LoginResponse(String accessToken, String tokenType, long expiresIn) {

    static LoginResponse from(AccessToken token) {
        return new LoginResponse(token.value(), "Bearer", token.expiresInSeconds());
    }

    @Override
    public String toString() {
        return "LoginResponse[accessToken=***, tokenType=" + tokenType + ", expiresIn=" + expiresIn + "]";
    }
}
