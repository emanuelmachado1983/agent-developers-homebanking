package com.homebanking.messaging.kafka;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdScalarDeserializer;

import java.math.BigDecimal;

/**
 * Kafka payload amounts ({@code BigDecimal}, D-06) must be JSON <strong>strings</strong> (D-12) in the exact format
 * {@code ^[0-9]+\.[0-9]{2}$} (D-15). Any other token (a JSON number in particular) or any other text ({@code "100"},
 * {@code "1e2"}, {@code " 100.00 "}, {@code "100.005"}, {@code "-5.00"}, ...) is an input mismatch: the payload cannot
 * be deserialized, so the record goes straight to {@code <topic>-dlt} without retries.
 * <p>
 * {@link PayloadValidator} already checks this on the JSON tree; this deserializer is the second line of defence, so
 * no amount can ever be read in another format by the envelope deserializer. The error never contains the value.
 */
public class JsonStringAmountDeserializer extends StdScalarDeserializer<BigDecimal> {

    public JsonStringAmountDeserializer() {
        super(BigDecimal.class);
    }

    @Override
    public BigDecimal deserialize(JsonParser parser, DeserializationContext context) {
        if (!parser.hasToken(JsonToken.VALUE_STRING)) {
            return context.reportInputMismatch(this, "Amounts must be JSON strings, got %s", parser.currentToken());
        }
        String text = parser.getString();
        if (!PayloadValidator.isAmountText(text)) {
            return context.reportInputMismatch(this, "Amounts must match %s",
                    PayloadValidator.AMOUNT_FORMAT.pattern());
        }
        return new BigDecimal(text);
    }
}
