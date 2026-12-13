package com.homebanking.fixeddeposits;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-000 §1: application.yml settings and the hexagonal package skeleton of ARCHITECTURE.md. */
class ServiceSkeletonTest {

    private static final String SERVICE = "fixed-deposits-service";
    private static final String PORT = "8085";
    private static final String PACKAGE_DIR = "src/main/java/com/homebanking/fixeddeposits";

    private static PropertySource<?> applicationYml() throws IOException {
        List<PropertySource<?>> sources =
                new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
        assertThat(sources).isNotEmpty();
        return sources.getFirst();
    }

    @Test
    void applicationYml_hasPortOwnH2DbOpenInViewFalseAndKafkaBootstrapFromEnvironment() throws IOException {
        PropertySource<?> yml = applicationYml();
        assertThat(String.valueOf(yml.getProperty("server.port"))).isEqualTo(PORT);
        assertThat(String.valueOf(yml.getProperty("spring.datasource.url"))).isEqualTo("jdbc:h2:mem:fixeddeposits");
        assertThat(String.valueOf(yml.getProperty("spring.jpa.open-in-view"))).isEqualTo("false");
        assertThat(String.valueOf(yml.getProperty("spring.kafka.bootstrap-servers")))
                .isEqualTo("${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}");
    }

    // D-010-04: default day length 1d, and a dev profile document with 1m
    @Test
    void applicationYml_defaultDayLengthIsOneDay_andDevProfileUsesOneMinute() throws IOException {
        List<PropertySource<?>> sources =
                new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
        assertThat(String.valueOf(sources.getFirst().getProperty("fixed-deposits.day-length"))).isEqualTo("1d");
        PropertySource<?> dev = sources.stream()
                .filter(s -> "dev".equals(s.getProperty("spring.config.activate.on-profile"))).findFirst()
                .orElseThrow();
        assertThat(String.valueOf(dev.getProperty("fixed-deposits.day-length"))).isEqualTo("1m");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "domain", "application/port/in", "application/port/out", "application/service",
            "adapter/in/web", "adapter/in/messaging", "adapter/out/persistence", "adapter/out/messaging", "config"})
    void hexagonalPackageExists(String packagePath) {
        Path dir = Path.of(PACKAGE_DIR, packagePath);
        assertThat(Files.isDirectory(dir)).as(dir.toString()).isTrue();
        try (var files = Files.list(dir)) {
            assertThat(files.anyMatch(f -> f.getFileName().toString().endsWith(".java")))
                    .as("%s has a package-info.java or a class", dir).isTrue();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }
}
