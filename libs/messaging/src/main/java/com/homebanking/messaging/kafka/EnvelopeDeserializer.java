package com.homebanking.messaging.kafka;

import com.homebanking.contracts.MessageTypes;
import com.homebanking.messaging.EnvelopeHeaders;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.serialization.Deserializer;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

import java.math.BigDecimal;

/**
 * Value deserializer: chooses the record class from the {@code messageType} header ({@link MessageTypes}) and reads
 * the JSON payload. A missing/unknown type, invalid JSON or an amount that is not a JSON string (D-12) throws, and
 * (wrapped in an {@code ErrorHandlingDeserializer}) sends the record to the DLT without retries.
 */
public class EnvelopeDeserializer implements Deserializer<Object> {

    private final JsonMapper jsonMapper;

    /**
     * @param jsonMapper base mapper; a copy of it is used, with amounts accepted only as JSON strings (D-12)
     */
    public EnvelopeDeserializer(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper.rebuild()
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
            return null;
        }
        String messageType = EnvelopeHeaders.read(headers, EnvelopeHeaders.MESSAGE_TYPE);
        Class<?> type = MessageTypes.classOf(messageType)
                .orElseThrow(() -> new SerializationException("Unknown messageType: " + messageType));
        try {
            return jsonMapper.readValue(data, type);
        } catch (JacksonException e) {
            // Original message only: no payload excerpt in logs.
            throw new SerializationException("Invalid " + messageType + " payload: " + e.getOriginalMessage(), e);
        } catch (IllegalArgumentException e) {
            throw new SerializationException("Invalid " + messageType + " payload: " + e.getMessage(), e);
        }
    }
}
