package com.homebanking.users.it;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D-001-02: the password limit is 72 characters and also 72 UTF-8 bytes (BCrypt only uses the first 72 bytes).
 * Registration rejects longer passwords with 400 VALIDATION_ERROR; login answers the same 401 UNAUTHORIZED as a wrong
 * password, never 500, and never accepts a longer password because its first 72 bytes match.
 */
class PasswordLengthLimitIntegrationTest extends UsersIntegrationTestSupport {

    /** 72 ASCII characters = 72 bytes. */
    static final String ASCII_72 = "A1" + "b".repeat(70);
    /** 73 ASCII characters. */
    static final String ASCII_73 = ASCII_72 + "c";
    /** 37 characters, exactly 72 UTF-8 bytes ('ñ' is 2 bytes). */
    static final String NON_ASCII_72_BYTES = "a1" + "ñ".repeat(35);
    /** 38 characters, 74 UTF-8 bytes. */
    static final String NON_ASCII_74_BYTES = "a1" + "ñ".repeat(36);
    /** "a1" + 20 emoji: 22 characters (code points), 42 UTF-16 units, 82 UTF-8 bytes. */
    static final String EMOJI_82_BYTES = "a1" + "😀".repeat(20);

    @Test
    void fixtures_haveTheIntendedLengths() {
        assertThat(ASCII_72).hasSize(72);
        assertThat(ASCII_73).hasSize(73);
        assertThat(NON_ASCII_72_BYTES).hasSize(37);
        assertThat(NON_ASCII_72_BYTES.getBytes(StandardCharsets.UTF_8)).hasSize(72);
        assertThat(NON_ASCII_74_BYTES).hasSize(38);
        assertThat(NON_ASCII_74_BYTES.getBytes(StandardCharsets.UTF_8)).hasSize(74);
        assertThat(EMOJI_82_BYTES.codePointCount(0, EMOJI_82_BYTES.length())).isEqualTo(22);
        assertThat(EMOJI_82_BYTES.getBytes(StandardCharsets.UTF_8)).hasSize(82);
    }

    // ---------------------------------------------------------------- registration

    // D-001-02 / AC-001-01: 72 ASCII characters is the upper bound and is accepted
    @Test
    void register_with72AsciiCharacterPassword_returns201AndCanLogIn() throws Exception {
        String email = uniqueEmail();
        registerOk(email, "Ana Perez", uniqueDni(), ASCII_72);

        assertThat(login(email, ASCII_72).getResponse().getStatus()).isEqualTo(200);
    }

    // D-001-02 / AC-001-04: 73 characters → 400 VALIDATION_ERROR on password
    @Test
    void register_with73CharacterPassword_returns400ValidationErrorOnPassword() throws Exception {
        String email = uniqueEmail();
        MvcResult result = register(body(email, "Ana Perez", uniqueDni(), ASCII_73));

        assertProblem(result, 400, "VALIDATION_ERROR");
        assertThat(errorFields(result)).contains("password");
        assertThat(content(result)).doesNotContain(ASCII_73);
        assertThat(jdbc.queryForObject("select count(*) from users where email = ?", Integer.class, email)).isZero();
    }

    // D-001-02: non-ASCII password of exactly 72 bytes (37 characters) is accepted and works at login
    @Test
    void register_withNonAsciiPasswordOfExactly72Bytes_returns201AndCanLogIn() throws Exception {
        String email = uniqueEmail();
        registerOk(email, "Ana Perez", uniqueDni(), NON_ASCII_72_BYTES);

        assertThat(login(email, NON_ASCII_72_BYTES).getResponse().getStatus()).isEqualTo(200);
    }

    // D-001-02: ≤72 characters but >72 UTF-8 bytes → 400 VALIDATION_ERROR, nothing stored
    @ParameterizedTest
    @ValueSource(strings = {"two-byte chars", "four-byte chars"})
    void register_withPasswordUnder72CharsButOver72Bytes_returns400ValidationError(String kind) throws Exception {
        String password = kind.startsWith("two") ? NON_ASCII_74_BYTES : EMOJI_82_BYTES;
        assertThat(password.length()).isLessThanOrEqualTo(72);
        String email = uniqueEmail();

        MvcResult result = register(body(email, "Ana Perez", uniqueDni(), password));

        assertProblem(result, 400, "VALIDATION_ERROR");
        assertThat(errorFields(result)).contains("password");
        assertThat(jdbc.queryForObject("select count(*) from users where email = ?", Integer.class, email)).isZero();
    }

    // ---------------------------------------------------------------- login

    // D-001-02 / D-001-03 / AC-001-08: over 72 characters at login → the same 401 as a wrong password, never 500
    @ParameterizedTest
    @ValueSource(ints = {73, 200, 10_000})
    void login_withPasswordOver72Characters_returnsSame401AsWrongPassword(int length) throws Exception {
        String email = uniqueEmail();
        registerOk(email);
        String longPassword = "A1" + "x".repeat(length - 2);

        MvcResult wrongPassword = login(email, "WrongPassw0rd");
        MvcResult tooLongKnown = login(email, longPassword);
        MvcResult tooLongUnknown = login(uniqueEmail(), longPassword);

        assertProblem(tooLongKnown, 401, "UNAUTHORIZED");
        assertProblem(tooLongUnknown, 401, "UNAUTHORIZED");
        assertSameResponse(tooLongKnown, wrongPassword);
        assertSameResponse(tooLongUnknown, wrongPassword);
        assertThat(content(tooLongKnown)).doesNotContain(longPassword.substring(0, 20));
    }

    // D-001-02: ≤72 characters but >72 UTF-8 bytes at login → the same 401 as a wrong password, never 500
    @ParameterizedTest
    @ValueSource(strings = {"two-byte chars", "four-byte chars"})
    void login_withPasswordUnder72CharsButOver72Bytes_returnsSame401AsWrongPassword(String kind) throws Exception {
        String password = kind.startsWith("two") ? NON_ASCII_74_BYTES : EMOJI_82_BYTES;
        String email = uniqueEmail();
        registerOk(email);

        MvcResult wrongPassword = login(email, "WrongPassw0rd");
        MvcResult overBytesKnown = login(email, password);
        MvcResult overBytesUnknown = login(uniqueEmail(), password);

        assertProblem(overBytesKnown, 401, "UNAUTHORIZED");
        assertProblem(overBytesUnknown, 401, "UNAUTHORIZED");
        assertSameResponse(overBytesKnown, wrongPassword);
        assertSameResponse(overBytesUnknown, wrongPassword);
    }

    // D-001-02: BCrypt truncation must not let "registered password + extra characters" log in
    @Test
    void login_withRegistered72CharPasswordPlusExtraCharacters_returns401() throws Exception {
        String email = uniqueEmail();
        registerOk(email, "Ana Perez", uniqueDni(), ASCII_72);

        MvcResult wrongPassword = login(email, "WrongPassw0rd");
        MvcResult extended = login(email, ASCII_72 + "anything");

        assertProblem(extended, 401, "UNAUTHORIZED");
        assertSameResponse(extended, wrongPassword);
    }

    // D-001-02: same for a 72-byte non-ASCII password extended past 72 bytes (still ≤72 characters)
    @Test
    void login_withRegistered72BytePasswordPlusExtraNonAsciiCharacter_returns401() throws Exception {
        String email = uniqueEmail();
        registerOk(email, "Ana Perez", uniqueDni(), NON_ASCII_72_BYTES);

        MvcResult extended = login(email, NON_ASCII_72_BYTES + "ñ");

        assertProblem(extended, 401, "UNAUTHORIZED");
        assertSameResponse(extended, login(email, "WrongPassw0rd"));
    }

    private static void assertSameResponse(MvcResult actual, MvcResult wrongPassword) {
        assertThat(actual.getResponse().getStatus()).isEqualTo(wrongPassword.getResponse().getStatus());
        assertThat(actual.getResponse().getContentType()).isEqualTo(wrongPassword.getResponse().getContentType());
        assertThat(content(actual)).isEqualTo(content(wrongPassword));
    }

    private static List<String> errorFields(MvcResult result) {
        Object errors = json(result).get("errors");
        assertThat(errors).as("errors array in %s", content(result)).isInstanceOf(List.class);
        return ((List<?>) errors).stream().map(e -> String.valueOf(((Map<?, ?>) e).get("field"))).toList();
    }
}
