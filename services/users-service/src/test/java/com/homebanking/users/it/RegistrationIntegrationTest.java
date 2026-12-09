package com.homebanking.users.it;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** SPEC-001 POST /api/auth/register. */
@ExtendWith(OutputCaptureExtension.class)
class RegistrationIntegrationTest extends UsersIntegrationTestSupport {

    // AC-001-01
    @Test
    void register_withValidData_returns201WithOnlyIdEmailFullNameAndRegisteredAt() throws Exception {
        String email = uniqueEmail();
        String dni = uniqueDni();
        Instant before = Instant.now();

        MvcResult result = register(body(email, "  Ana Perez  ", dni, VALID_PASSWORD));

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType())
                .isCompatibleWith(MediaType.APPLICATION_JSON)).isTrue();
        Map<String, Object> response = json(result);
        assertThat(response).containsOnlyKeys("id", "email", "fullName", "registeredAt");
        assertThatCode(() -> UUID.fromString((String) response.get("id"))).doesNotThrowAnyException();
        assertThat(response).containsEntry("email", email).containsEntry("fullName", "Ana Perez");
        Instant registeredAt = Instant.parse((String) response.get("registeredAt"));
        assertThat(registeredAt).isBetween(before.minusSeconds(5), Instant.now().plusSeconds(5));
    }

    // AC-001-01
    @Test
    void register_responseNeverContainsPasswordHashOrDni() throws Exception {
        String dni = uniqueDni();
        MvcResult result = register(body(uniqueEmail(), "Ana Perez", dni, VALID_PASSWORD));

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        String content = content(result);
        assertThat(json(content)).doesNotContainKeys("password", "passwordHash", "dni", "hash");
        assertThat(content).doesNotContain(VALID_PASSWORD, dni, "$2a$", "$2b$", "$2y$");
    }

    // AC-001-02
    @Test
    void register_storesPasswordAsBCryptHashThatMatchesThePassword() throws Exception {
        String password = "An0therSecretPass";
        String id = (String) registerOk(uniqueEmail(), "Ana Perez", uniqueDni(), password).get("id");

        Map<String, Object> row = jdbc.queryForMap("select * from users where id = ?", UUID.fromString(id));
        String hash = String.valueOf(row.entrySet().stream()
                .filter(e -> e.getKey().toLowerCase(Locale.ROOT).contains("password"))
                .findFirst().orElseThrow(() -> new AssertionError("no password column in " + row.keySet()))
                .getValue());

        assertThat(hash).matches("^\\$2[aby]?\\$\\d{2}\\$[./A-Za-z0-9]{53}$");
        assertThat(BCrypt.checkpw(password, hash)).isTrue();
        assertThat(BCrypt.checkpw(password + "x", hash)).isFalse();
        // the plain password is stored nowhere in the row
        assertThat(row.values()).noneMatch(v -> String.valueOf(v).contains(password));
    }

    // AC-001-02
    @Test
    void register_samePasswordTwice_producesDifferentSaltedHashes() throws Exception {
        String id1 = (String) registerOk(uniqueEmail(), "Ana Perez", uniqueDni(), VALID_PASSWORD).get("id");
        String id2 = (String) registerOk(uniqueEmail(), "Ana Perez", uniqueDni(), VALID_PASSWORD).get("id");

        String hash1 = jdbc.queryForObject("select password_hash from users where id = ?", String.class,
                UUID.fromString(id1));
        String hash2 = jdbc.queryForObject("select password_hash from users where id = ?", String.class,
                UUID.fromString(id2));
        assertThat(hash1).isNotEqualTo(hash2);
    }

    // AC-001-03
    @Test
    void register_withSameEmailInAnyLetterCase_returns409EmailAlreadyExists() throws Exception {
        String local = "case-" + UUID.randomUUID();
        registerOk(local + "@example.com");

        for (String variant : List.of(local + "@example.com", (local + "@EXAMPLE.COM"),
                (local + "@example.com").toUpperCase(Locale.ROOT), "Case-" + local.substring(5) + "@Example.Com")) {
            MvcResult result = register(body(variant, "Other Person", uniqueDni(), VALID_PASSWORD));
            assertProblem(result, 409, "EMAIL_ALREADY_EXISTS");
        }
    }

    // AC-001-03
    @Test
    void register_withMixedCaseEmail_storesItLowercaseAndBlocksTheLowercaseVariant() throws Exception {
        String mixed = "Mixed.Case-" + UUID.randomUUID() + "@Example.COM";
        String id = (String) registerOk(mixed, "Ana Perez", uniqueDni(), VALID_PASSWORD).get("id");

        String stored = jdbc.queryForObject("select email from users where id = ?", String.class, UUID.fromString(id));
        assertThat(stored).isEqualTo(mixed.toLowerCase(Locale.ROOT));

        assertProblem(register(body(mixed.toLowerCase(Locale.ROOT), "Other Person", uniqueDni(), VALID_PASSWORD)),
                409, "EMAIL_ALREADY_EXISTS");
    }

    // AC-001-03
    @Test
    void register_withDuplicateDni_returns409DniAlreadyExists() throws Exception {
        String dni = uniqueDni();
        registerOk(uniqueEmail(), "Ana Perez", dni, VALID_PASSWORD);

        MvcResult result = register(body(uniqueEmail(), "Other Person", dni, VALID_PASSWORD));

        assertProblem(result, 409, "DNI_ALREADY_EXISTS");
        assertThat(content(result)).doesNotContain(dni);
    }

    // AC-001-03: a 409 does not create the user
    @Test
    void register_duplicateRejected_doesNotStoreASecondUser() throws Exception {
        String email = uniqueEmail();
        String dni = uniqueDni();
        registerOk(email, "Ana Perez", dni, VALID_PASSWORD);
        register(body(email.toUpperCase(Locale.ROOT), "Other Person", uniqueDni(), VALID_PASSWORD));
        String otherEmail = uniqueEmail();
        register(body(otherEmail, "Other Person", dni, VALID_PASSWORD));

        assertThat(jdbc.queryForObject("select count(*) from users where lower(email) = ?", Integer.class, email))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from users where email = ?", Integer.class, otherEmail))
                .isZero();
        assertThat(jdbc.queryForObject("select count(*) from users where dni = ?", Integer.class, dni)).isEqualTo(1);
    }

    static Stream<Arguments> invalidSingleFields() {
        String okEmail = "valid@example.com";
        String okName = "Ana Perez";
        String okDni = "12345678";
        String okPass = VALID_PASSWORD;
        return Stream.of(
                Arguments.of("email missing", "email", null, okName, okDni, okPass),
                Arguments.of("email blank", "email", "   ", okName, okDni, okPass),
                Arguments.of("email no at", "email", "not-an-email", okName, okDni, okPass),
                Arguments.of("email no domain", "email", "user@", okName, okDni, okPass),
                Arguments.of("email no local part", "email", "@example.com", okName, okDni, okPass),
                Arguments.of("email 255 chars", "email", "a".repeat(243) + "@example.com", okName, okDni, okPass),
                Arguments.of("fullName missing", "fullName", okEmail, null, okDni, okPass),
                Arguments.of("fullName blank", "fullName", okEmail, "    ", okDni, okPass),
                Arguments.of("fullName 1 char", "fullName", okEmail, "A", okDni, okPass),
                Arguments.of("fullName 1 char after trim", "fullName", okEmail, "   A   ", okDni, okPass),
                Arguments.of("fullName 101 chars", "fullName", okEmail, "A".repeat(101), okDni, okPass),
                Arguments.of("dni missing", "dni", okEmail, okName, null, okPass),
                Arguments.of("dni 6 digits", "dni", okEmail, okName, "123456", okPass),
                Arguments.of("dni 9 digits", "dni", okEmail, okName, "123456789", okPass),
                Arguments.of("dni with letter", "dni", okEmail, okName, "1234567a", okPass),
                Arguments.of("dni with dots", "dni", okEmail, okName, "12.345.678", okPass),
                Arguments.of("dni blank", "dni", okEmail, okName, "        ", okPass),
                Arguments.of("password missing", "password", okEmail, okName, okDni, null),
                Arguments.of("password 7 chars", "password", okEmail, okName, okDni, "Abcdef1"),
                Arguments.of("password 73 chars", "password", okEmail, okName, okDni, "A1" + "b".repeat(71)),
                Arguments.of("password no digit", "password", okEmail, okName, okDni, "OnlyLetters"),
                Arguments.of("password no letter", "password", okEmail, okName, okDni, "1234567890"),
                Arguments.of("password blank", "password", okEmail, okName, okDni, "        "));
    }

    // AC-001-04
    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidSingleFields")
    void register_withInvalidField_returns400WithThatFieldInErrors(String caseName, String field, String email,
                                                                   String fullName, String dni, String password)
            throws Exception {
        MvcResult result = register(body(email, fullName, dni, password));

        assertProblem(result, 400, "VALIDATION_ERROR");
        assertThat(errorFields(result)).contains(field);
        if (password != null) {
            assertThat(content(result)).doesNotContain(password.isBlank() ? "\u0000" : password);
        }
    }

    // AC-001-04
    @Test
    void register_withEveryFieldInvalid_returns400ListingEachFailingField() throws Exception {
        MvcResult result = register(body("nope", "A", "12", "short"));

        assertProblem(result, 400, "VALIDATION_ERROR");
        assertThat(errorFields(result)).contains("email", "fullName", "dni", "password");
        assertErrorsHaveMessages(result);
    }

    // AC-001-04
    @Test
    void register_withEmptyObject_returns400ListingEachMissingField() throws Exception {
        MvcResult result = register("{}");

        assertProblem(result, 400, "VALIDATION_ERROR");
        assertThat(errorFields(result)).contains("email", "fullName", "dni", "password");
        assertErrorsHaveMessages(result);
    }

    // AC-001-04
    @Test
    void register_withMalformedJson_returns400ValidationError() throws Exception {
        assertProblem(register("{\"email\": \"a@b.com\", "), 400, "VALIDATION_ERROR");
        assertProblem(register("not json at all"), 400, "VALIDATION_ERROR");
    }

    // AC-001-04: the invalid request does not create a user
    @Test
    void register_invalid_storesNothing() throws Exception {
        String email = uniqueEmail();
        register(body(email, "Ana Perez", "123", VALID_PASSWORD));

        assertThat(jdbc.queryForObject("select count(*) from users where email = ?", Integer.class, email)).isZero();
    }

    static Stream<Arguments> validBoundaries() {
        return Stream.of(
                Arguments.of("dni 7 digits", null, "Ana Perez", "1234567", VALID_PASSWORD),
                Arguments.of("fullName 2 chars", null, "Al", null, VALID_PASSWORD),
                Arguments.of("fullName 100 chars", null, "A".repeat(100), null, VALID_PASSWORD),
                Arguments.of("password 8 chars", null, "Ana Perez", null, "abcdefg1"),
                Arguments.of("password 72 chars", null, "Ana Perez", null, "A1" + "b".repeat(70)),
                Arguments.of("email 254 chars", "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "."
                        + "d".repeat(57) + ".com", "Ana Perez", null, VALID_PASSWORD));
    }

    // AC-001-01 / AC-001-04: boundary values are accepted
    @ParameterizedTest(name = "{0}")
    @MethodSource("validBoundaries")
    void register_withBoundaryValues_returns201(String caseName, String email, String fullName, String dni,
                                                String password) throws Exception {
        String actualEmail = email != null ? email : uniqueEmail();
        if (email != null) {
            assertThat(email).hasSize(254);
        }
        String actualDni = dni != null ? dni : uniqueDni();

        MvcResult result = register(body(actualEmail, fullName, actualDni, password));

        assertThat(result.getResponse().getStatus()).as(content(result)).isEqualTo(201);
    }

    // CONVENTIONS: every error is a ProblemDetail, never a stack trace or framework page
    @Test
    void register_withUnsupportedContentType_returnsProblemDetail() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register").contentType(MediaType.TEXT_PLAIN)
                .content(body(uniqueEmail(), "Ana Perez", uniqueDni(), VALID_PASSWORD))).andReturn();

        assertThat(result.getResponse().getStatus()).isBetween(400, 499);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType()).isCompatibleWith(PROBLEM_JSON))
                .isTrue();
        assertNoInternals(content(result));
    }

    // users-service CLAUDE.md: password, hash and DNI never in logs
    @Test
    void registerAndLogin_neverLogPasswordHashDniOrToken(CapturedOutput output) throws Exception {
        String email = uniqueEmail();
        String dni = uniqueDni();
        String password = "LogCheckPassw0rd";
        String id = (String) registerOk(email, "Log Checker", dni, password).get("id");
        register(body(email, "Log Checker", uniqueDni(), password));      // 409 email
        register(body(uniqueEmail(), "Log Checker", dni, password));      // 409 dni
        register(body("bad", "Log Checker", dni, password));              // 400
        MvcResult loginOk = login(email, password);
        login(email, "WrongPassw0rd");
        login(uniqueEmail(), password);

        String token = (String) json(loginOk).get("accessToken");
        String hash = jdbc.queryForObject("select password_hash from users where id = ?", String.class,
                UUID.fromString(id));
        assertThat(output.getAll()).doesNotContain(password, dni, hash, token, "WrongPassw0rd");
        // 409 paths: no SQL statement / constraint-violation text (would carry the bound email and DNI)
        assertThat(output.getAll().toLowerCase(Locale.ROOT)).doesNotContain(email.toLowerCase(Locale.ROOT),
                "insert into users", "sql statement", "unique index or primary key violation", "binding parameter",
                "sqlstate", "constraintviolationexception", "dataintegrityviolationexception");
    }

    private static List<String> errorFields(MvcResult result) {
        Object errors = json(result).get("errors");
        assertThat(errors).as("errors array in %s", content(result)).isInstanceOf(List.class);
        return ((List<?>) errors).stream().map(e -> String.valueOf(((Map<?, ?>) e).get("field"))).toList();
    }

    private static void assertErrorsHaveMessages(MvcResult result) {
        List<?> errors = (List<?>) json(result).get("errors");
        assertThat(errors).allSatisfy(e -> assertThat(String.valueOf(((Map<?, ?>) e).get("message"))).isNotBlank());
    }
}
