package com.homebanking.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GatewayApplicationTest {

    @LocalServerPort
    int port;

    // AC-000-02
    @Test
    void starts_andHealthIsUp() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body().replace(" ", "")).contains("\"status\":\"UP\"");
    }

    // SPEC-002 / SPEC-000: gateway on port 8088
    @Test
    void applicationYml_usesPort8088() throws Exception {
        var yml = new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml")).getFirst();
        assertThat(String.valueOf(yml.getProperty("server.port"))).isEqualTo("8088");
    }
}
