package com.homebanking.fixeddeposits.adapter.in.web;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Accepts only a JSON integer that fits an {@code int}: a string, a decimal such as {@code 30.5}, a boolean or an
 * out-of-range number is rejected instead of being coerced (400).
 */
class StrictIntegerDeserializer extends ValueDeserializer<Integer> {

    @Override
    public Integer deserialize(JsonParser parser, DeserializationContext context) {
        if (parser.currentToken() == JsonToken.VALUE_NUMBER_INT && parser.getNumberType() != JsonParser.NumberType.BIG_INTEGER
                && parser.getNumberType() != JsonParser.NumberType.LONG) {
            return parser.getIntValue();
        }
        throw MismatchedInputException.from(parser, Integer.class, "must be a JSON integer");
    }
}
