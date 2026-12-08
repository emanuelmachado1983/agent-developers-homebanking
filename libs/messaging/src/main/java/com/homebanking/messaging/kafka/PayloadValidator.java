package com.homebanking.messaging.kafka;

import com.homebanking.contracts.v1.CreditAccount;
import com.homebanking.contracts.v1.DebitAccount;
import com.homebanking.contracts.v1.LedgerEntryRecorded;
import com.homebanking.messaging.InvalidMessageException;
import tools.jackson.databind.JsonNode;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Structural checks of a Kafka payload (JSON tree) before it is turned into its contract record.
 * <ul>
 *     <li>D-14 required fields: every component of the record must be present and non-null, except the ones listed
 *     in {@link #optionalFields(Class)}. The list is explicit per record class, so a record added later has every
 *     field required until someone decides otherwise (fail safe).</li>
 *     <li>D-15 amounts: every {@code BigDecimal} component, when present, must be a JSON string matching exactly
 *     {@code ^\d+\.\d{2}$} (ASCII digits, no sign, no exponent, no spaces, exactly 2 decimals). Business limits
 *     (&gt; 0, maximum) stay in each service's {@code Money}.</li>
 * </ul>
 * Error messages name the field and the rule only, never the value (no payload in logs).
 */
public final class PayloadValidator {

    /** D-15: the only accepted amount format. ASCII digits only (no Unicode digits). */
    public static final Pattern AMOUNT_FORMAT = Pattern.compile("^[0-9]+\\.[0-9]{2}$");

    /**
     * D-14: the only fields that may be null or missing, per record class. Every other component is required.
     * Keep in sync with docs/EVENTS.md: only {@code requestedBy}, {@code reference} and {@code description} may be null.
     */
    private static final Map<Class<?>, Set<String>> OPTIONAL_FIELDS = Map.of(
            DebitAccount.class, Set.of("requestedBy", "description"),
            CreditAccount.class, Set.of("description"),
            LedgerEntryRecorded.class, Set.of("description", "reference"));

    static {
        // A typo in the optional list must fail at startup, not silently make a field required.
        OPTIONAL_FIELDS.forEach((type, names) -> {
            Set<String> components = componentNames(type);
            for (String name : names) {
                if (!components.contains(name)) {
                    throw new IllegalStateException(
                            "Optional field '" + name + "' is not a component of " + type.getName());
                }
            }
        });
    }

    private PayloadValidator() {
    }

    /** @return the components of {@code recordClass} that may be null or missing (D-14); empty for any other record */
    public static Set<String> optionalFields(Class<?> recordClass) {
        return OPTIONAL_FIELDS.getOrDefault(recordClass, Set.of());
    }

    /**
     * @param type        the contract record the payload must become
     * @param payload     the payload as a JSON tree
     * @param messageType {@code messageType} header value (for the error message)
     * @throws InvalidMessageException if the payload breaks D-14 or D-15
     */
    public static void validate(Class<?> type, JsonNode payload, String messageType) {
        if (!type.isRecord()) {
            throw new InvalidMessageException(messageType + " is not mapped to a contract record");
        }
        if (payload == null || !payload.isObject()) {
            throw new InvalidMessageException("Invalid " + messageType + " payload: not a JSON object");
        }
        Set<String> optional = optionalFields(type);
        for (RecordComponent component : type.getRecordComponents()) {
            String name = component.getName();
            JsonNode value = payload.get(name);
            boolean absent = value == null || value.isNull() || value.isMissingNode();
            if (absent) {
                if (optional.contains(name)) {
                    continue;
                }
                throw new InvalidMessageException(
                        "Invalid " + messageType + " payload: required field '" + name + "' is null or missing");
            }
            if (component.getType() == BigDecimal.class && !isAmount(value)) {
                throw new InvalidMessageException("Invalid " + messageType + " payload: field '" + name
                        + "' must be a JSON string matching " + AMOUNT_FORMAT.pattern());
            }
        }
    }

    /** @return {@code true} if the text is a valid amount (D-15) */
    public static boolean isAmountText(String text) {
        return text != null && AMOUNT_FORMAT.matcher(text).matches();
    }

    private static boolean isAmount(JsonNode value) {
        return value.isString() && isAmountText(value.stringValue());
    }

    private static Set<String> componentNames(Class<?> type) {
        return Arrays.stream(type.getRecordComponents()).map(RecordComponent::getName).collect(Collectors.toSet());
    }
}
