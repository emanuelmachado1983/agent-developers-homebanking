package com.homebanking.contracts;

import com.homebanking.contracts.v1.AccountCreditRejected;
import com.homebanking.contracts.v1.AccountCredited;
import com.homebanking.contracts.v1.AccountDebitRejected;
import com.homebanking.contracts.v1.AccountDebited;
import com.homebanking.contracts.v1.AccountOpened;
import com.homebanking.contracts.v1.CreditAccount;
import com.homebanking.contracts.v1.DebitAccount;
import com.homebanking.contracts.v1.LedgerEntryRecorded;
import com.homebanking.contracts.v1.TransferCompleted;
import com.homebanking.contracts.v1.TransferFailed;
import com.homebanking.contracts.v1.UserRegistered;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-000 §2: {@code Topics} constants for all topics and the {@code messageType} ↔ record registry. */
class TopicsAndMessageTypesTest {

    /** docs/EVENTS.md, "Messages": {@code <Name>.v<version>} → record. */
    private static final Map<String, Class<?>> DOCUMENTED = new LinkedHashMap<>();

    static {
        DOCUMENTED.put("UserRegistered.v1", UserRegistered.class);
        DOCUMENTED.put("AccountOpened.v1", AccountOpened.class);
        DOCUMENTED.put("LedgerEntryRecorded.v1", LedgerEntryRecorded.class);
        DOCUMENTED.put("DebitAccount.v1", DebitAccount.class);
        DOCUMENTED.put("CreditAccount.v1", CreditAccount.class);
        DOCUMENTED.put("AccountDebited.v1", AccountDebited.class);
        DOCUMENTED.put("AccountDebitRejected.v1", AccountDebitRejected.class);
        DOCUMENTED.put("AccountCredited.v1", AccountCredited.class);
        DOCUMENTED.put("AccountCreditRejected.v1", AccountCreditRejected.class);
        DOCUMENTED.put("TransferCompleted.v1", TransferCompleted.class);
        DOCUMENTED.put("TransferFailed.v1", TransferFailed.class);
    }

    @Test
    void topics_declaresEveryStageOneTopic() throws IllegalAccessException {
        var values = new java.util.ArrayList<String>();
        for (Field field : Topics.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) {
                values.add((String) field.get(null));
            }
        }
        assertThat(values).containsExactlyInAnyOrder(
                "users.events", "accounts.events", "accounts.commands", "transfers.replies", "transfers.events");
    }

    @Test
    void messageTypes_registryContainsExactlyTheDocumentedTypes() {
        assertThat(MessageTypes.all()).containsExactlyInAnyOrderEntriesOf(DOCUMENTED);
    }

    @Test
    void messageTypes_resolvesBothWays() {
        DOCUMENTED.forEach((type, clazz) -> {
            assertThat(MessageTypes.classOf(type)).contains(clazz);
            assertThat(MessageTypes.typeOf(clazz)).contains(type);
        });
    }

    @Test
    void messageTypes_unknownValues_resolveToEmpty() {
        assertThat(MessageTypes.classOf("DebitAccount.v2")).isEmpty();
        assertThat(MessageTypes.classOf("DebitAccount")).isEmpty();
        assertThat(MessageTypes.classOf(null)).isEmpty();
        assertThat(MessageTypes.typeOf(String.class)).isEmpty();
        assertThat(MessageTypes.typeOf(null)).isEmpty();
    }

    @Test
    void messageTypes_followTheNamingConvention() {
        assertThat(MessageTypes.all().keySet()).allMatch(type -> type.matches("[A-Z][A-Za-z]+\\.v[0-9]+"));
    }
}
