package com.homebanking.messaging.kafka;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.jdk.NumberDeserializers;
import tools.jackson.databind.deser.std.StdScalarDeserializer;

import java.math.BigDecimal;

/**
 * Kafka payload amounts ({@code BigDecimal}, D-06) must be JSON <strong>strings</strong> (D-12). Any other token, a JSON
 * number in particular, is an input mismatch: the payload cannot be deserialized, so the record goes straight to
 * {@code <topic>-dlt} without retries, like any other deserialization error.
 */
public class JsonStringAmountDeserializer extends StdScalarDeserializer<BigDecimal> {

    public JsonStringAmountDeserializer() {
        super(BigDecimal.class);
    }

    @Override
    public BigDecimal deserialize(JsonParser parser, DeserializationContext context) {
        if (parser.hasToken(JsonToken.VALUE_STRING)) {
            return NumberDeserializers.BigDecimalDeserializer.instance.deserialize(parser, context);
        }
        return context.reportInputMismatch(this, "Amounts must be JSON strings, got %s", parser.currentToken());
    }
}
