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

    /** Read from application-test.yml, the only place where fake secrets live. */
    static final String SECRET = loadSecret();
    /** A different, equally long secret (derived, not hard-coded). */
    static final String OTHER_SECRET = new StringBuilder(SECRET).reverse().toString();
    static final String ISSUER = "homebanking-users";
    static final String USER = "7f0c1d52-3b6e-4a8e-9a55-2f1d6c0b9e11";

    private TestTokens() {
    }

    private static String loadSecret() {
        var yaml = new org.springframework.beans.factory.config.YamlPropertiesFactoryBean();
        yaml.setResources(new org.springframework.core.io.ClassPathResource("application-test.yml"));
        return yaml.getObject().getProperty("app.jwt.secret");
    }

    static String withoutExp() {
        return build(JWSAlgorithm.HS256, SECRET, ISSUER, USER, null);
    }

    static String valid() {
        return build(JWSAlgorithm.HS256, SECRET, ISSUER, USER, Instant.now().plusSeconds(300));
    }

    static String validFor(String sub) {
        return build(JWSAlgorithm.HS256, SECRET, ISSUER, sub, Instant.now().plusSeconds(300));
    }

    static String build(JWSAlgorithm alg, String secret, String issuer, String sub, Instant exp) {
        try {
            JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                    .issueTime(Date.from(Instant.now().minusSeconds(600)));
            if (exp != null) {
                claims.expirationTime(Date.from(exp));
            }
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
