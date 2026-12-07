package com.homebanking.messaging.kafka;

import org.apache.kafka.common.serialization.Serializer;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

/**
 * Value serializer for every message: {@code byte[]} as is (e.g. a non-deserializable record forwarded to the DLT),
 * {@code String} as UTF-8 (the JSON stored in the outbox), anything else as JSON.
 */
public class EnvelopeSerializer implements Serializer<Object> {

    private final JsonMapper jsonMapper;

    public EnvelopeSerializer(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public byte[] serialize(String topic, Object data) {
        if (data == null) {
            return null;
        }
        if (data instanceof byte[] bytes) {
            return bytes;
        }
        if (data instanceof String json) {
            return json.getBytes(StandardCharsets.UTF_8);
        }
        return jsonMapper.writeValueAsBytes(data);
    }
}
