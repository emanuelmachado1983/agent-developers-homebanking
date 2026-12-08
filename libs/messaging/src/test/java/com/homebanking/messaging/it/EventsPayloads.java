package com.homebanking.messaging.it;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Valid JSON payloads of every v1 message, written from docs/EVENTS.md (field names and order as documented, amounts as
 * strings with 2 decimals), as another service would send them. Values are raw JSON tokens so a test can replace any
 * field with {@code null}, remove it, or put any other token in it.
 */
final class EventsPayloads {

    /** D-14: the only fields that may be null or missing. */
    static final Set<String> OPTIONAL_FIELDS = Set.of("requestedBy", "reference", "description");

    /** Every v1 message type of docs/EVENTS.md. */
    static final List<String> MESSAGE_TYPES = List.of(
            "UserRegistered.v1", "AccountOpened.v1", "LedgerEntryRecorded.v1", "DebitAccount.v1", "CreditAccount.v1",
            "AccountDebited.v1", "AccountDebitRejected.v1", "AccountCredited.v1", "AccountCreditRejected.v1",
            "TransferCompleted.v1", "TransferFailed.v1");

    private EventsPayloads() {
    }

    static String str(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> out.append(c);
            }
        }
        return out.append('"').toString();
    }

    private static String uuid() {
        return str(UUID.randomUUID().toString());
    }

    /** A valid payload of the message type: field name → raw JSON token, in the documented order. */
    static LinkedHashMap<String, String> valid(String messageType) {
        LinkedHashMap<String, String> f = new LinkedHashMap<>();
        String at = str("2026-12-07T10:00:00Z");
        switch (messageType) {
            case "UserRegistered.v1" -> {
                f.put("userId", uuid());
                f.put("email", str("ana@example.com"));
                f.put("fullName", str("Ana Perez"));
                f.put("registeredAt", at);
            }
            case "AccountOpened.v1" -> {
                f.put("accountNumber", str("0000000001"));
                f.put("ownerId", uuid());
                f.put("type", str("SAVINGS"));
                f.put("currency", str("ARS"));
                f.put("openedAt", at);
            }
            case "LedgerEntryRecorded.v1" -> {
                f.put("entryId", uuid());
                f.put("accountNumber", str("0000000001"));
                f.put("ownerId", uuid());
                f.put("entryType", str("TRANSFER_OUT"));
                f.put("amount", str("100.00"));
                f.put("currency", str("ARS"));
                f.put("balanceAfter", str("250.50"));
                f.put("description", str("Rent"));
                f.put("reference", uuid());
                f.put("recordedAt", at);
            }
            case "DebitAccount.v1" -> {
                f.put("operationId", uuid());
                f.put("sagaId", uuid());
                f.put("accountNumber", str("0000000001"));
                f.put("requestedBy", uuid());
                f.put("amount", str("100.00"));
                f.put("currency", str("ARS"));
                f.put("entryType", str("TRANSFER_OUT"));
                f.put("description", str("Rent"));
            }
            case "CreditAccount.v1" -> {
                f.put("operationId", uuid());
                f.put("sagaId", uuid());
                f.put("accountNumber", str("0000000002"));
                f.put("amount", str("100.00"));
                f.put("currency", str("ARS"));
                f.put("entryType", str("TRANSFER_IN"));
                f.put("description", str("Rent"));
            }
            case "AccountDebited.v1", "AccountCredited.v1" -> {
                f.put("operationId", uuid());
                f.put("sagaId", uuid());
                f.put("accountNumber", str("0000000001"));
                f.put("amount", str("100.00"));
                f.put("balanceAfter", str("250.50"));
            }
            case "AccountDebitRejected.v1", "AccountCreditRejected.v1" -> {
                f.put("operationId", uuid());
                f.put("sagaId", uuid());
                f.put("accountNumber", str("0000000001"));
                f.put("reason", str("INSUFFICIENT_FUNDS"));
            }
            case "TransferCompleted.v1" -> {
                f.put("transferId", uuid());
                f.put("sourceAccountNumber", str("0000000001"));
                f.put("destinationAccountNumber", str("0000000002"));
                f.put("amount", str("100.00"));
                f.put("currency", str("ARS"));
                f.put("completedAt", at);
            }
            case "TransferFailed.v1" -> {
                f.put("transferId", uuid());
                f.put("sourceAccountNumber", str("0000000001"));
                f.put("destinationAccountNumber", str("0000000002"));
                f.put("amount", str("100.00"));
                f.put("currency", str("ARS"));
                f.put("reason", str("INSUFFICIENT_FUNDS"));
                f.put("compensated", "false");
                f.put("failedAt", at);
            }
            default -> throw new IllegalArgumentException(messageType);
        }
        return f;
    }

    /** Fields of the message type that D-14 makes required. */
    static List<String> requiredFields(String messageType) {
        return valid(messageType).keySet().stream().filter(n -> !OPTIONAL_FIELDS.contains(n)).toList();
    }

    /** Optional fields (D-14) that the message type has. */
    static List<String> optionalFields(String messageType) {
        return valid(messageType).keySet().stream().filter(OPTIONAL_FIELDS::contains).toList();
    }

    /** Valid payload with one field set to a raw token; a {@code null} token removes the field. */
    static String with(String messageType, String field, String token) {
        LinkedHashMap<String, String> fields = valid(messageType);
        if (!fields.containsKey(field)) {
            throw new IllegalArgumentException(messageType + " has no field " + field);
        }
        if (token == null) {
            fields.remove(field);
        } else {
            fields.put(field, token);
        }
        return render(fields);
    }

    static String render(Map<String, String> fields) {
        List<String> parts = new ArrayList<>();
        fields.forEach((name, token) -> parts.add(str(name) + ":" + token));
        return parts.stream().collect(Collectors.joining(",", "{", "}"));
    }

    static byte[] bytes(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }
}
