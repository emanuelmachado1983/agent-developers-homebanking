package com.homebanking.users.it;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** SPEC-001 GET /api/users/me (protected, X-User-Id). */
class CurrentUserIntegrationTest extends UsersIntegrationTestSupport {

    private MvcResult me(String userId) throws Exception {
        var request = get("/api/users/me").accept(MediaType.APPLICATION_JSON);
        if (userId != null) {
            request.header("X-User-Id", userId);
        }
        return mockMvc.perform(request).andReturn();
    }

    // AC-001-09
    @Test
    void me_withValidUserId_returns200WithTheRegisteredProfile() throws Exception {
        String dni = uniqueDni();
        Map<String, Object> registered = registerOk(uniqueEmail(), "Ana Perez", dni, VALID_PASSWORD);

        MvcResult result = me((String) registered.get("id"));

        assertThat(result.getResponse().getStatus()).as(content(result)).isEqualTo(200);
        Map<String, Object> body = json(result);
        assertThat(body).containsOnlyKeys("id", "email", "fullName", "registeredAt");
        assertThat(body).isEqualTo(registered);
        assertThat(content(result)).doesNotContain(dni, VALID_PASSWORD, "$2a$", "$2b$", "$2y$");
    }

    // AC-001-09
    @Test
    void me_withoutUserIdHeader_returns401() throws Exception {
        assertProblem(me(null), 401, "UNAUTHORIZED");
    }

    // AC-001-09: an empty header is the same as a missing one
    @Test
    void me_withBlankUserIdHeader_returns401() throws Exception {
        assertProblem(me(""), 401, "UNAUTHORIZED");
    }

    // SPEC-001: 404 USER_NOT_FOUND if the id doesn't exist
    @Test
    void me_withUnknownUserId_returns404UserNotFound() throws Exception {
        MvcResult result = me(UUID.randomUUID().toString());

        assertProblem(result, 404, "USER_NOT_FOUND");
    }

    // Ownership: the header decides whose profile is returned; never another user's data
    @Test
    void me_returnsOnlyTheProfileOfTheUserInTheHeader() throws Exception {
        Map<String, Object> userA = registerOk(uniqueEmail(), "User Aaa", uniqueDni(), VALID_PASSWORD);
        Map<String, Object> userB = registerOk(uniqueEmail(), "User Bbb", uniqueDni(), VALID_PASSWORD);

        MvcResult result = me((String) userB.get("id"));

        assertThat(json(result)).isEqualTo(userB);
        assertThat(content(result)).doesNotContain((String) userA.get("id"), (String) userA.get("email"), "User Aaa");
    }

    // Non-UUID header: never 200 and never a 500 (exact status is a spec question, see report)
    @Test
    void me_withNonUuidUserId_isRejectedAsClientError() throws Exception {
        MvcResult result = me("not-a-uuid");

        assertThat(result.getResponse().getStatus()).isIn(401, 404);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType()).isCompatibleWith(PROBLEM_JSON))
                .isTrue();
        assertNoInternals(content(result));
    }
}
