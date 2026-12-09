package com.homebanking.users.it;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * D-001-04 / CONVENTIONS (Logging): email, DNI and full name are personal data and never appear in any log output
 * (application, framework or SQL), on success or on error. Registration races are covered in
 * {@link ConcurrentRegistrationIntegrationTest}.
 */
@ExtendWith(OutputCaptureExtension.class)
class PersonalDataNotLoggedIntegrationTest extends UsersIntegrationTestSupport {

    // D-001-04: successful registration, /me and successful login
    @Test
    void successfulRegistrationLoginAndMe_neverLogEmailDniOrFullName(CapturedOutput output) throws Exception {
        String email = uniqueEmail();
        String dni = uniqueDni();
        String name = uniqueFullName();

        String id = (String) registerOk(email, name, dni, VALID_PASSWORD).get("id");
        MvcResult loginOk = login(email, VALID_PASSWORD);
        assertThat(loginOk.getResponse().getStatus()).isEqualTo(200);
        MvcResult me = mockMvc.perform(get("/api/users/me").header("X-User-Id", id)).andReturn();
        assertThat(me.getResponse().getStatus()).isEqualTo(200);

        assertNotLogged(output, email, dni, name);
    }

    // D-001-04: failed logins (wrong password, unknown email, oversized password, missing fields)
    @Test
    void failedLogins_neverLogEmailDniOrFullName(CapturedOutput output) throws Exception {
        String email = uniqueEmail();
        String dni = uniqueDni();
        String name = uniqueFullName();
        registerOk(email, name, dni, VALID_PASSWORD);
        String unknownEmail = uniqueEmail();

        assertProblem(login(email, "WrongPassw0rd"), 401, "UNAUTHORIZED");
        assertProblem(login(unknownEmail, VALID_PASSWORD), 401, "UNAUTHORIZED");
        assertProblem(login(email, "A1" + "x".repeat(200)), 401, "UNAUTHORIZED");
        assertProblem(login(email, "a1" + "ñ".repeat(36)), 401, "UNAUTHORIZED");
        MvcResult noPassword = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}")).andReturn();
        assertThat(noPassword.getResponse().getStatus()).isBetween(400, 499);

        assertNotLogged(output, email, unknownEmail, dni, name);
    }

    // D-001-04: validation errors (each field invalid while the others carry real personal data) and malformed JSON
    @Test
    void validationErrors_neverLogEmailDniOrFullName(CapturedOutput output) throws Exception {
        String email = uniqueEmail();
        String dni = uniqueDni();
        String name = uniqueFullName();
        String invalidEmail = "not-an-email-" + uniqueDni();
        String invalidDni = uniqueDni() + "9";                                  // 9 digits
        String invalidName = uniqueFullName() + "x".repeat(90);                 // > 100 chars

        assertProblem(register(body(invalidEmail, name, dni, VALID_PASSWORD)), 400, "VALIDATION_ERROR");
        assertProblem(register(body(email, invalidName, dni, VALID_PASSWORD)), 400, "VALIDATION_ERROR");
        assertProblem(register(body(email, name, invalidDni, VALID_PASSWORD)), 400, "VALIDATION_ERROR");
        assertProblem(register(body(email, name, dni, "short")), 400, "VALIDATION_ERROR");
        assertProblem(register(body(email, name, dni, "a1" + "ñ".repeat(36))), 400, "VALIDATION_ERROR");
        assertProblem(register("{\"email\":\"" + email + "\",\"fullName\":\"" + name + "\",\"dni\":\"" + dni + "\","),
                400, "VALIDATION_ERROR");
        assertProblem(register("{\"email\":\"" + email + "\",\"fullName\":\"" + name + "\",\"dni\":" + dni
                + ",\"password\":[\"x\"]}"), 400, "VALIDATION_ERROR");

        assertNotLogged(output, email, dni, name, invalidEmail, invalidDni, invalidName.substring(0, 25));
    }

    // D-001-04: 409 duplicates (sequential); races are in ConcurrentRegistrationIntegrationTest
    @Test
    void duplicateRegistrations_neverLogEmailDniOrFullName(CapturedOutput output) throws Exception {
        String email = uniqueEmail();
        String dni = uniqueDni();
        String name = uniqueFullName();
        String secondName = uniqueFullName();
        String secondEmail = uniqueEmail();
        String secondDni = uniqueDni();
        registerOk(email, name, dni, VALID_PASSWORD);

        assertProblem(register(body(email.toUpperCase(Locale.ROOT), secondName, secondDni, VALID_PASSWORD)),
                409, "EMAIL_ALREADY_EXISTS");
        assertProblem(register(body(secondEmail, secondName, dni, VALID_PASSWORD)), 409, "DNI_ALREADY_EXISTS");

        assertNotLogged(output, email, dni, name, secondName, secondEmail, secondDni);
    }

    private static void assertNotLogged(CapturedOutput output, String... values) {
        String all = output.getAll().toLowerCase(Locale.ROOT);
        for (String value : List.of(values)) {
            assertThat(all).as("logs must not contain personal data '%s'", value)
                    .doesNotContain(value.toLowerCase(Locale.ROOT));
        }
    }
}
