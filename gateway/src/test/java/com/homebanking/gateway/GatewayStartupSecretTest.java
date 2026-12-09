package com.homebanking.gateway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class GatewayStartupSecretTest {

    private ConfigurableApplicationContext start(String secret) {
        return new SpringApplicationBuilder(GatewayApplication.class).web(WebApplicationType.REACTIVE)
                .profiles("test").run("--server.port=0", "--app.jwt.secret=" + secret);
    }

    // D-002-01
    @Test
    void startup_withMissingSecret_fails() {
        assertThatThrownBy(() -> start("")).isInstanceOf(Exception.class);
    }

    // D-002-01
    @Test
    void startup_withSecretShorterThan32_failsAndDoesNotLogTheSecret(CapturedOutput output) {
        String shortSecret = "only-31-chars-secret-zzzzzzzzz"; // 30 chars
        assertThat(shortSecret.length()).isLessThan(32);
        assertThatThrownBy(() -> start(shortSecret)).isInstanceOf(Exception.class);
        assertThat(output.getAll()).doesNotContain(shortSecret);
    }

    // D-002-01 boundary: 31 fails
    @Test
    void startup_with31CharSecret_fails() {
        assertThatThrownBy(() -> start("a".repeat(31))).isInstanceOf(Exception.class);
    }

    // D-002-01 boundary: 32 starts, and the secret is never logged
    @Test
    void startup_with32CharSecret_succeedsAndDoesNotLogTheSecret(CapturedOutput output) {
        String secret = TestTokens.OTHER_SECRET; // 32 chars, derived from the test yml secret
        assertThat(secret.length()).isEqualTo(32);
        try (ConfigurableApplicationContext ctx = start(secret)) {
            assertThat(ctx.isRunning()).isTrue();
        }
        assertThat(output.getAll()).doesNotContain(secret);
    }
}
