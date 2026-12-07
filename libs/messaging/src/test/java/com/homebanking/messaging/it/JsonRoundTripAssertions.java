package com.homebanking.messaging.it;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** AC-000-09 assertions shared by the plain-mapper and Spring Boot mapper tests. */
final class JsonRoundTripAssertions {

    private JsonRoundTripAssertions() {
    }

    static void assertRoundTrip(JsonMapper mapper, Object record) {
        String json = mapper.writeValueAsString(record);
        Object back = mapper.readValue(json, record.getClass());

        assertThat(back).as("round trip of %s", json).isEqualTo(record);
        assertThat(mapper.writeValueAsString(back)).isEqualTo(json);

        JsonNode tree = mapper.readTree(json);
        String type = record.getClass().getSimpleName();
        for (RecordComponent component : record.getClass().getRecordComponents()) {
            String name = component.getName();
            Object value;
            try {
                value = component.getAccessor().invoke(record);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            if (value == null) {
                assertThat(tree.get(name) == null || tree.get(name).isNull()).as("%s.%s null", type, name).isTrue();
                continue;
            }
            assertThat(tree.has(name)).as("JSON of %s has field %s", type, name).isTrue();
            if (component.getType() == BigDecimal.class) {
                JsonNode amount = tree.get(name);
                assertThat(amount.isString()).as("%s.%s is a JSON string: %s", type, name, json).isTrue();
                assertThat(amount.asString()).matches("-?[0-9]+\\.[0-9]{2}");
            }
            if (component.getType() == Instant.class) {
                assertThat(tree.get(name).isString()).as("%s.%s is an ISO-8601 string: %s", type, name, json).isTrue();
                assertThat(Instant.parse(tree.get(name).asString())).isEqualTo(value);
            }
        }
        assertThat(tree.size()).isLessThanOrEqualTo(record.getClass().getRecordComponents().length);
    }
}
