package com.homebanking.gateway;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

final class TestTokens {

    static final String SECRET = "test-only-fake-jwt-secret-000032";
    static final String ISSUER = "homebanking-users";
    static final String USER = "7f0c1d52-3b6e-4a8e-9a55-2f1d6c0b9e11";

    private TestTokens() {
    }

    static String valid() {
        return build(JWSAlgorithm.HS256, SECRET, ISSUER, USER, Instant.now().plusSeconds(300));
    }

    static String validFor(String sub) {
        return build(JWSAlgorithm.HS256, SECRET, ISSUER, sub, Instant.now().plusSeconds(300));
    }

    static String build(JWSAlgorithm alg, String secret, String issuer, String sub, Instant exp) {
        try {
            JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().expirationTime(Date.from(exp))
                    .issueTime(Date.from(Instant.now().minusSeconds(600)));
            if (issuer != null) {
                claims.issuer(issuer);
            }
            if (sub != null) {
                claims.subject(sub);
            }
            SignedJWT jwt = new SignedJWT(new JWSHeader(alg), claims.build());
            jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String algNone() {
        JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject(USER)
                .expirationTime(Date.from(Instant.now().plusSeconds(300))).build();
        return new PlainJWT(claims).serialize();
    }
}
