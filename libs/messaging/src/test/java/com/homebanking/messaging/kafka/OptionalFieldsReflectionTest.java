package com.homebanking.messaging.kafka;

import com.homebanking.contracts.MessageTypes;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D-14: every field of every v1 record is required except {@code requestedBy}, {@code reference} and
 * {@code description}. For every class registered in {@link MessageTypes} (so a record added later is covered too),
 * the optional fields the library applies are exactly the record's components that have one of those three names.
 */
class OptionalFieldsReflectionTest {

    private static final Set<String> D14_OPTIONAL = Set.of("requestedBy", "reference", "description");

    // D-14 (reflective, every registered message type)
    @Test
    void optionalFields_ofEveryRegisteredRecord_equalItsComponentsNamedRequestedByReferenceOrDescription() {
        assertThat(MessageTypes.all()).as("registry is not empty (the check is not vacuous)").hasSize(11);
        for (Map.Entry<String, Class<?>> entry : MessageTypes.all().entrySet()) {
            Class<?> type = entry.getValue();
            assertThat(type.isRecord()).as("%s is a record", entry.getKey()).isTrue();
            Set<String> expected = Arrays.stream(type.getRecordComponents())
                    .map(RecordComponent::getName)
                    .filter(D14_OPTIONAL::contains)
                    .collect(Collectors.toSet());
            assertThat(PayloadValidator.optionalFields(type))
                    .as("D-14 optional fields of %s", entry.getKey())
                    .containsExactlyInAnyOrderElementsOf(expected);
        }
    }

    // D-14: at least one record has each of the three optional names (otherwise the reflective test proves little)
    @Test
    void theThreeOptionalNames_appearInTheContracts() {
        Set<String> all = MessageTypes.all().values().stream()
                .flatMap(type -> Arrays.stream(type.getRecordComponents()))
                .map(RecordComponent::getName)
                .collect(Collectors.toSet());
        assertThat(all).containsAll(D14_OPTIONAL);
    }
}
