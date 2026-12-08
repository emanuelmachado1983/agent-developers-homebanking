package com.homebanking.messaging.kafka;

import com.homebanking.contracts.MessageTypes;
import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.serialization.Deserializer;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

import java.math.BigDecimal;

/**
 * Value deserializer: chooses the record class from the {@code messageType} header ({@link MessageTypes}) and reads
 * the JSON payload. It throws (and, wrapped in an {@code ErrorHandlingDeserializer}, sends the record to the DLT
 * without retries, never reaching the listener) when:
 * <ul>
 *     <li>the {@code messageType} header is missing or unknown, or the payload is not valid JSON / not an object;</li>
 *     <li>the payload has a duplicate key at any level (H-9): which value would win is ambiguous;</li>
 *     <li>a required field is null or missing (D-14, see {@link PayloadValidator});</li>
 *     <li>an amount is not a JSON string in the exact format {@code ^[0-9]+\.[0-9]{2}$} (D-12, D-15).</li>
 * </ul>
 * A null value (tombstone) never reaches a deserializer (the Kafka client skips it); it is rejected by
 * {@link CorrelationRecordInterceptor} instead (H-3). Error messages never contain payload values.
 */
public class EnvelopeDeserializer implements Deserializer<Object> {

    private final JsonMapper jsonMapper;

    /**
     * @param jsonMapper base mapper; a copy of it is used, with amounts accepted only as strict JSON strings (D-15)
     *                   and duplicate keys rejected (H-9). The base mapper is not changed.
     */
    public EnvelopeDeserializer(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper.rebuild()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .addModule(new SimpleModule("homebanking-json-string-amounts")
                        .addDeserializer(BigDecimal.class, new JsonStringAmountDeserializer()))
                .build();
    }

    @Override
    public Object deserialize(String topic, byte[] data) {
        throw new SerializationException("Cannot deserialize a message without headers (messageType is required)");
    }

    @Override
    public Object deserialize(String topic, Headers headers, byte[] data) {
        if (data == null) {
            // H-3: a tombstone is an invalid message (defensive: the Kafka client normally skips the deserializer).
            throw new SerializationException("Null value (tombstone) is not a valid message");
        }
        String messageType = EnvelopeHeaders.read(headers, EnvelopeHeaders.MESSAGE_TYPE);
        Class<?> type = MessageTypes.classOf(messageType)
                .orElseThrow(() -> new SerializationException("Unknown messageType: " + safe(messageType)));
        try {
            JsonNode tree = jsonMapper.readTree(data);
            PayloadValidator.validate(type, tree, messageType);
            return jsonMapper.treeToValue(tree, type);
        } catch (InvalidMessageException e) {
            throw new SerializationException(e.getMessage(), e);
        } catch (JacksonException e) {
            // Field path and error kind only: Jackson's own message may quote payload values.
            throw new SerializationException("Invalid " + messageType + " payload: " + describe(e));
        } catch (IllegalArgumentException e) {
            // e.g. Amounts.normalize in a record constructor; our own messages, no payload excerpt.
            throw new SerializationException("Invalid " + messageType + " payload: " + e.getClass().getSimpleName());
        }
    }

    private static String describe(JacksonException e) {
        String field = e.getPath().stream()
                .map(JacksonException.Reference::getPropertyName)
                .filter(name -> name != null)
                .reduce((first, second) -> first + "." + second)
                .orElse(null);
        String kind = e.getClass().getSimpleName();
        return field == null ? "unreadable JSON (" + kind + ")" : "cannot read field '" + field + "' (" + kind + ")";
    }

    /** Header values are untrusted: bounded and without control characters in messages/logs. */
    private static String safe(String value) {
        if (value == null) {
            return "null";
        }
        String cleaned = value.replaceAll("\\p{Cntrl}", "?");
        return cleaned.length() > 100 ? cleaned.substring(0, 100) + "..." : cleaned;
    }
}
