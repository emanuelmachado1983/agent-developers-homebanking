package com.homebanking.fixeddeposits.adapter.in.web;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Accepts only a JSON string: an amount sent as a JSON number (or anything else) is rejected instead of being
 * coerced, so floating point never touches money (docs/CONVENTIONS.md). The result is a 400.
 */
class StrictStringDeserializer extends ValueDeserializer<String> {

    @Override
    public String deserialize(JsonParser parser, DeserializationContext context) {
        if (parser.currentToken() == JsonToken.VALUE_STRING) {
            return parser.getString();
        }
        throw MismatchedInputException.from(parser, String.class, "must be a JSON string");
    }
}
