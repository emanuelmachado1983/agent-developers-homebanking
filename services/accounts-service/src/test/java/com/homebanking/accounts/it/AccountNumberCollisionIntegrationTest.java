package com.homebanking.accounts.it;

import com.homebanking.accounts.application.port.out.AccountNumberGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;

/** Account number collision (SPEC-003 Domain: accountNumber unique, generated): the opening retries with a new number. */
class AccountNumberCollisionIntegrationTest extends AccountsIntegrationTestSupport {

    @MockitoSpyBean
    AccountNumberGenerator generator;

    @Test
    void open_whenTheGeneratedNumberIsTaken_retriesWithANewNumber_andSucceeds() throws Exception {
        String taken = openAccount(UUID.randomUUID(), "CAJA_AHORRO", "ARS");
        doReturn(taken).doCallRealMethod().when(generator).nextAccountNumber();
        UUID user = UUID.randomUUID();

        MvcResult result = postJson("/api/accounts", user, "{\"type\":\"CAJA_AHORRO\",\"currency\":\"ARS\"}");

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        String number = (String) body(result).get("accountNumber");
        assertThat(number).matches("\\d{10}").isNotEqualTo(taken);
        assertThat(jdbc.queryForObject("select count(*) from account where account_number = ?", Integer.class, taken))
                .isEqualTo(1);
    }

    @Test
    void open_whenEveryAttemptCollides_isNotReportedAsAccountAlreadyExists_andLeavesNothing() throws Exception {
        String taken = openAccount(UUID.randomUUID(), "CAJA_AHORRO", "ARS");
        doReturn(taken).when(generator).nextAccountNumber();
        UUID user = UUID.randomUUID();

        MvcResult result = postJson("/api/accounts", user, "{\"type\":\"CAJA_AHORRO\",\"currency\":\"ARS\"}");

        assertThat(result.getResponse().getStatus()).isNotEqualTo(409).isNotEqualTo(201);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("ACCOUNT_ALREADY_EXISTS");
        doCallRealMethod().when(generator).nextAccountNumber();
        assertThat(jdbc.queryForObject("select count(*) from account where owner_id = ?", Integer.class,
                user)).isZero();
    }
}
