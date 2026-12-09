package com.homebanking.users.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Shared setup for SPEC-001 integration tests: the whole service with an embedded broker. Other services are never
 * started; {@code users.events} is read with a plain {@link KafkaTestConsumer}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EmbeddedKafka(brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
abstract class UsersIntegrationTestSupport {

    /** Same obviously fake value as application-test.yml (exactly 32 characters). */
    static final String TEST_SECRET = "test-only-fake-jwt-secret-000032";
    static final String USERS_EVENTS = "users.events";
    static final String VALID_PASSWORD = "Passw0rdSecret";
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final MediaType PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON;

    /** DNIs must be unique per DB; one counter for the whole JVM is enough (8 digits). */
    private static final AtomicInteger DNI_SEQUENCE = new AtomicInteger(20_000_000);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    EmbeddedKafkaBroker broker;

    @Autowired
    JdbcTemplate jdbc;

    @LocalServerPort
    int port;

    static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    /** A full name that can only appear in the logs if the service logged it (D-001-04). */
    static String uniqueFullName() {
        return "Fullname " + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    static String uniqueDni() {
        return String.valueOf(DNI_SEQUENCE.incrementAndGet());
    }

    static String body(String email, String fullName, String dni, String password) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("email", email);
        body.put("fullName", fullName);
        body.put("dni", dni);
        body.put("password", password);
        return JSON.writeValueAsString(body);
    }

    static String loginBody(String email, String password) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("email", email);
        body.put("password", password);
        return JSON.writeValueAsString(body);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> json(String content) {
        return JSON.readValue(content, Map.class);
    }

    static Map<String, Object> json(MvcResult result) {
        return json(content(result));
    }

    static String content(MvcResult result) {
        try {
            return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    MvcResult register(String requestBody) throws Exception {
        return mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(requestBody))
                .andReturn();
    }

    MvcResult login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(loginBody(email, password))).andReturn();
    }

    /** Registers a valid user and returns the 201 body. */
    Map<String, Object> registerOk(String email, String fullName, String dni, String password) throws Exception {
        MvcResult result = register(body(email, fullName, dni, password));
        assertThat(result.getResponse().getStatus()).as(content(result)).isEqualTo(201);
        return json(result);
    }

    Map<String, Object> registerOk(String email) throws Exception {
        return registerOk(email, "Test User", uniqueDni(), VALID_PASSWORD);
    }

    /** Real HTTP call (for concurrency tests, where MockMvc's single-threaded assumptions don't apply). */
    HttpResponse<String> httpPost(HttpClient client, String path, String requestBody) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("Content-Type", "application/json")
                        .timeout(Duration.ofSeconds(30))
                        .POST(HttpRequest.BodyPublishers.ofString(requestBody)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    static void assertProblem(MvcResult result, int status, String errorCode) {
        String content = content(result);
        assertThat(result.getResponse().getStatus()).as(content).isEqualTo(status);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType()).isCompatibleWith(PROBLEM_JSON))
                .as("content type %s", result.getResponse().getContentType()).isTrue();
        Map<String, Object> problem = json(content);
        assertThat(problem).containsEntry("status", status).containsEntry("errorCode", errorCode).containsKey("title");
        assertNoInternals(content);
    }

    /** CONVENTIONS: never stack traces, SQL, class names. */
    static void assertNoInternals(String content) {
        assertThat(content).doesNotContain("Exception", "at com.", "at org.", "java.", "org.hibernate",
                "SQL", "constraint", "CONSTRAINT", "uk_", "PUBLIC.");
    }

    /**
     * Registers a sentinel user and waits until its event arrives. The relay publishes rows in order, so once the
     * sentinel is on the topic every earlier committed row is too. Returns all records read so far.
     */
    List<ConsumerRecord<String, String>> drainUsingSentinel(KafkaTestConsumer consumer) throws Exception {
        String sentinelId = String.valueOf(registerOk(uniqueEmail()).get("id"));
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(consumer.poll()).anyMatch(r -> sentinelId.equals(r.key())));
        return consumer.records();
    }
}
