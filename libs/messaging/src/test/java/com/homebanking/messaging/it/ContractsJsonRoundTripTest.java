package com.homebanking.messaging.it;

import com.homebanking.contracts.MessageTypes;
import com.homebanking.contracts.v1.AccountCredited;
import com.homebanking.contracts.v1.AccountDebited;
import com.homebanking.contracts.v1.CreditAccount;
import com.homebanking.contracts.v1.DebitAccount;
import com.homebanking.contracts.v1.LedgerEntryRecorded;
import com.homebanking.contracts.v1.TransferCompleted;
import com.homebanking.contracts.v1.TransferFailed;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * AC-000-09 with a plain Jackson 3 {@link JsonMapper} (no Spring customisation). The same checks run with the
 * Spring Boot mapper in {@link ContractsJsonRoundTripWithBootMapperTest}.
 */
class ContractsJsonRoundTripTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    static List<Object> samples() {
        return ContractSamples.all();
    }

    @Test
    void samples_coverEveryRegisteredMessage() {
        Set<Class<?>> covered = samples().stream().map(Object::getClass).collect(Collectors.toSet());
        assertThat(covered).containsExactlyInAnyOrderElementsOf(MessageTypes.all().values());
    }

    // AC-000-09
    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void everyRecord_roundTripsThroughJsonUnchanged(Object record) {
        JsonRoundTripAssertions.assertRoundTrip(MAPPER, record);
    }

    // AC-000-09
    @Test
    void amounts_areSerializedAsStringsWithTwoDecimals() {
        UUID id = UUID.randomUUID();
        String debit = MAPPER.writeValueAsString(
                new DebitAccount(id, id, "0000000001", null, new BigDecimal("100"), "ARS", "TRANSFER_OUT", "x"));
        assertThat(debit).contains("\"amount\":\"100.00\"");

        String credit = MAPPER.writeValueAsString(
                new CreditAccount(id, id, "0000000001", new BigDecimal("1500.5"), "ARS", "TRANSFER_IN", "x"));
        assertThat(credit).contains("\"amount\":\"1500.50\"");

        String debited = MAPPER.writeValueAsString(
                new AccountDebited(id, id, "0000000001", new BigDecimal("100.00"), new BigDecimal("0")));
        assertThat(debited).contains("\"amount\":\"100.00\"").contains("\"balanceAfter\":\"0.00\"");

        String credited = MAPPER.writeValueAsString(
                new AccountCredited(id, id, "0000000001", new BigDecimal("1000000"), new BigDecimal("1000000.1")));
        assertThat(credited).contains("\"amount\":\"1000000.00\"").contains("\"balanceAfter\":\"1000000.10\"");

        String entry = MAPPER.writeValueAsString(new LedgerEntryRecorded(id, "0000000001", id, "DEPOSIT",
                new BigDecimal("5"), "USD", new BigDecimal("12.3"), "d", null, ContractSamples.AT));
        assertThat(entry).contains("\"amount\":\"5.00\"").contains("\"balanceAfter\":\"12.30\"");

        String completed = MAPPER.writeValueAsString(new TransferCompleted(id, "0000000001", "0000000002",
                new BigDecimal("100"), "ARS", ContractSamples.AT));
        assertThat(completed).contains("\"amount\":\"100.00\"");

        String failed = MAPPER.writeValueAsString(new TransferFailed(id, "0000000001", "0000000002",
                new BigDecimal("100"), "ARS", "INSUFFICIENT_FUNDS", false, ContractSamples.AT));
        assertThat(failed).contains("\"amount\":\"100.00\"").contains("\"compensated\":false");
    }

    // AC-000-09 (amounts in the JSON of other services arrive as strings)
    @Test
    void amountsSentAsStrings_areReadBackWithTwoDecimals() {
        String json = "{\"operationId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"sagaId\":\"22222222-2222-2222-2222-222222222222\",\"accountNumber\":\"0000000001\","
                + "\"requestedBy\":null,\"amount\":\"100.00\",\"currency\":\"ARS\",\"entryType\":\"TRANSFER_OUT\","
                + "\"description\":\"x\"}";
        DebitAccount read = MAPPER.readValue(json, DebitAccount.class);
        assertThat(read.amount()).isEqualTo(new BigDecimal("100.00"));
        assertThat(read.requestedBy()).isNull();
        assertThat(MAPPER.readValue(MAPPER.writeValueAsString(read), DebitAccount.class)).isEqualTo(read);
    }

    /** CONVENTIONS "Money": more than 2 decimals is never rounded silently. */
    @Test
    void amountWithThreeDecimals_isNeverRoundedSilently() {
        UUID id = UUID.randomUUID();
        BigDecimal threeDecimals = new BigDecimal("100.005");

        assertThatThrownBy(() -> new DebitAccount(id, id, "0000000001", null, threeDecimals, "ARS", "TRANSFER_OUT", "x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AccountDebited(id, id, "0000000001", new BigDecimal("1.00"), threeDecimals))
                .as("balanceAfter too")
                .isInstanceOf(IllegalArgumentException.class);

        String json = "{\"operationId\":\"" + id + "\",\"sagaId\":\"" + id + "\",\"accountNumber\":\"0000000001\","
                + "\"requestedBy\":null,\"amount\":\"100.005\",\"currency\":\"ARS\",\"entryType\":\"TRANSFER_OUT\","
                + "\"description\":\"x\"}";
        assertThatThrownBy(() -> MAPPER.readValue(json, DebitAccount.class))
                .as("reading 3 decimals from JSON is rejected, not rounded")
                .isInstanceOf(RuntimeException.class);
    }
}
