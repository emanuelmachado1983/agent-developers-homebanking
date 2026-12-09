package com.homebanking.users;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * SPEC-001 JWT / users-service CLAUDE.md: the service must fail to start if JWT_SECRET is missing or shorter than
 * 32 characters (that 32 characters are accepted is proved by every integration test: the test secret is exactly 32).
 * Command-line args win over any JWT_SECRET in the environment, so the build does not depend on it.
 */
@ExtendWith(OutputCaptureExtension.class)
class JwtSecretStartupTest {

    private static Throwable startWithSecretArg(String secretArg) {
        ConfigurableApplicationContext[] started = new ConfigurableApplicationContext[1];
        Throwable failure = catchThrowable(() -> started[0] = new SpringApplicationBuilder(UsersServiceApplication.class)
                .run(secretArg,
                        "--server.port=0",
                        "--spring.datasource.url=jdbc:h2:mem:startup-" + UUID.randomUUID(),
                        "--spring.kafka.bootstrap-servers=localhost:1",
                        "--homebanking.messaging.outbox.relay.enabled=false"));
        if (started[0] != null) {
            started[0].close();
        }
        return failure;
    }

    @ParameterizedTest(name = "[{0}]")
    @ValueSource(strings = {"--app.jwt.secret=", "--app.jwt.secret=   ",
            "--app.jwt.secret=fake-short-secret-31-chars-xxxx"})
    void startup_withMissingBlankOrShortSecret_fails(String secretArg, CapturedOutput output) {
        assertThat("fake-short-secret-31-chars-xxxx").hasSize(31);

        Throwable failure = startWithSecretArg(secretArg);

        assertThat(failure).as("the service must not start with %s", secretArg).isNotNull();
        assertThat(messages(failure).toLowerCase(Locale.ROOT)).contains("jwt");
        // the rejected secret value is never printed
        assertThat(output.getAll()).doesNotContain("fake-short-secret-31-chars-xxxx");
    }

    @Test
    void applicationYml_takesSecretOnlyFromEnvironment_andDefaultsTo15Minutes() throws Exception {
        List<PropertySource<?>> sources =
                new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
        PropertySource<?> yml = sources.getFirst();

        assertThat(String.valueOf(yml.getProperty("app.jwt.secret"))).isEqualTo("${JWT_SECRET:}");
        Object minutes = yml.getProperty("app.jwt.expiration-minutes");
        assertThat(minutes == null ? "15" : String.valueOf(minutes)).isEqualTo("15");
    }

    private static String messages(Throwable failure) {
        StringBuilder all = new StringBuilder();
        for (Throwable t = failure; t != null; t = t.getCause()) {
            all.append(t.getMessage()).append('\n');
        }
        return all.toString();
    }
}
