package com.homebanking.contracts.v1;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SPEC-000 §2 + D-06: one record per message of docs/EVENTS.md, field names exactly as documented, in the documented
 * order, with the types decided in D-06. The expected shapes are copied from docs/EVENTS.md, not from the code.
 */
class ContractRecordsShapeTest {

    private static Map<String, Class<?>> fields(Object... nameTypePairs) {
        Map<String, Class<?>> map = new LinkedHashMap<>();
        for (int i = 0; i < nameTypePairs.length; i += 2) {
            map.put((String) nameTypePairs[i], (Class<?>) nameTypePairs[i + 1]);
        }
        return map;
    }

    static Stream<Arguments> documentedMessages() {
        return Stream.of(
                Arguments.of(UserRegistered.class, fields(
                        "userId", UUID.class, "email", String.class, "fullName", String.class,
                        "registeredAt", Instant.class)),
                Arguments.of(AccountOpened.class, fields(
                        "accountNumber", String.class, "ownerId", UUID.class, "type", String.class,
                        "currency", String.class, "openedAt", Instant.class)),
                Arguments.of(LedgerEntryRecorded.class, fields(
                        "entryId", UUID.class, "accountNumber", String.class, "ownerId", UUID.class,
                        "entryType", String.class, "amount", BigDecimal.class, "currency", String.class,
                        "balanceAfter", BigDecimal.class, "description", String.class, "reference", String.class,
                        "recordedAt", Instant.class)),
                Arguments.of(DebitAccount.class, fields(
                        "operationId", UUID.class, "sagaId", UUID.class, "accountNumber", String.class,
                        "requestedBy", UUID.class, "amount", BigDecimal.class, "currency", String.class,
                        "entryType", String.class, "description", String.class)),
                Arguments.of(CreditAccount.class, fields(
                        "operationId", UUID.class, "sagaId", UUID.class, "accountNumber", String.class,
                        "amount", BigDecimal.class, "currency", String.class, "entryType", String.class,
                        "description", String.class)),
                Arguments.of(AccountDebited.class, fields(
                        "operationId", UUID.class, "sagaId", UUID.class, "accountNumber", String.class,
                        "amount", BigDecimal.class, "balanceAfter", BigDecimal.class)),
                Arguments.of(AccountDebitRejected.class, fields(
                        "operationId", UUID.class, "sagaId", UUID.class, "accountNumber", String.class,
                        "reason", String.class)),
                Arguments.of(AccountCredited.class, fields(
                        "operationId", UUID.class, "sagaId", UUID.class, "accountNumber", String.class,
                        "amount", BigDecimal.class, "balanceAfter", BigDecimal.class)),
                Arguments.of(AccountCreditRejected.class, fields(
                        "operationId", UUID.class, "sagaId", UUID.class, "accountNumber", String.class,
                        "reason", String.class)),
                Arguments.of(TransferCompleted.class, fields(
                        "transferId", UUID.class, "sourceAccountNumber", String.class,
                        "destinationAccountNumber", String.class, "amount", BigDecimal.class,
                        "currency", String.class, "completedAt", Instant.class)),
                Arguments.of(TransferFailed.class, fields(
                        "transferId", UUID.class, "sourceAccountNumber", String.class,
                        "destinationAccountNumber", String.class, "amount", BigDecimal.class,
                        "currency", String.class, "reason", String.class, "compensated", boolean.class,
                        "failedAt", Instant.class)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("documentedMessages")
    void record_hasExactlyTheDocumentedFieldsAndTypes(Class<?> type, Map<String, Class<?>> expected) {
        assertThat(type.isRecord()).as("%s is a record", type.getSimpleName()).isTrue();
        Map<String, Class<?>> actual = new LinkedHashMap<>();
        for (RecordComponent component : type.getRecordComponents()) {
            actual.put(component.getName(), component.getType());
        }
        assertThat(actual).containsExactlyEntriesOf(expected);
    }

    @Test
    void contractsPackage_containsOneRecordPerDocumentedMessage_andNothingElse() throws IOException {
        Set<String> documented = documentedMessages()
                .map(args -> ((Class<?>) args.get()[0]).getSimpleName())
                .collect(Collectors.toSet());
        Path compiled = Path.of("target", "classes", "com", "homebanking", "contracts", "v1");
        List<String> topLevelClasses;
        try (Stream<Path> files = Files.list(compiled)) {
            topLevelClasses = files.map(p -> p.getFileName().toString())
                    .filter(name -> name.endsWith(".class") && !name.contains("$") && !name.equals("package-info.class"))
                    .map(name -> name.substring(0, name.length() - ".class".length()))
                    .toList();
        }
        assertThat(topLevelClasses).containsExactlyInAnyOrderElementsOf(documented);
    }

    @Test
    void noMoneyFieldUsesFloatingPoint() {
        documentedMessages().map(args -> (Class<?>) args.get()[0]).forEach(type ->
                assertThat(Arrays.stream(type.getRecordComponents()).map(RecordComponent::getType))
                        .as(type.getSimpleName())
                        .doesNotContain(double.class, Double.class, float.class, Float.class));
    }
}
