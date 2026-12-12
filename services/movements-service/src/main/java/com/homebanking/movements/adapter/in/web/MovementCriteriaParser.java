package com.homebanking.movements.adapter.in.web;

import com.homebanking.movements.domain.EntryType;
import com.homebanking.movements.domain.MovementCriteria;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Turns the query parameters of the statement endpoints into {@link MovementCriteria}, collecting every error. */
final class MovementCriteriaParser {

    /** The filters plus the page to read. */
    record Parsed(MovementCriteria criteria, int page, int size) {
    }

    private final List<RequestValidationException.Violation> violations = new ArrayList<>();

    private MovementCriteriaParser() {
    }

    /**
     * @param size capped at {@code maxSize}
     * @throws RequestValidationException with every invalid parameter
     */
    static Parsed parse(UUID ownerId, String accountNumber, String from, String to, String[] entryTypes, int page,
                        int size, int maxSize) {
        MovementCriteriaParser parser = new MovementCriteriaParser();
        Instant fromInstant = parser.instant("from", from);
        Instant toInstant = parser.instant("to", to);
        if (fromInstant != null && toInstant != null && !fromInstant.isBefore(toInstant)) {
            parser.violations.add(new RequestValidationException.Violation("from", "must be before 'to'"));
        }
        Set<EntryType> types = EnumSet.noneOf(EntryType.class);
        if (entryTypes != null) {
            for (String code : entryTypes) {
                EntryType.fromCode(code).ifPresentOrElse(types::add, () -> parser.violations.add(
                        new RequestValidationException.Violation("entryType", "is not a known entry type")));
            }
        }
        if (page < 0) {
            parser.violations.add(
                    new RequestValidationException.Violation("page", "must be greater than or equal to 0"));
        }
        if (size < 1) {
            parser.violations.add(new RequestValidationException.Violation("size", "must be greater than 0"));
        }
        if (!parser.violations.isEmpty()) {
            throw new RequestValidationException(parser.violations);
        }
        return new Parsed(new MovementCriteria(ownerId, accountNumber, fromInstant, toInstant, types), page,
                Math.min(size, maxSize));
    }

    private Instant instant(String field, String value) {
        if (value == null) {
            return null;
        }
        try {
            return Instant.parse(value.strip());
        } catch (DateTimeParseException e) {
            violations.add(new RequestValidationException.Violation(field,
                    "must be an ISO-8601 UTC instant, e.g. 2026-12-12T03:00:00Z"));
            return null;
        }
    }
}
