package com.homebanking.movements.adapter.in.web;

import com.homebanking.movements.application.port.in.GetMovementsQuery;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Protected read-only endpoints; the owner is {@code X-User-Id}. An account that is not the caller's answers exactly
 * like a missing one (404).
 */
@RestController
@RequestMapping(path = "/api/movements", produces = MediaType.APPLICATION_JSON_VALUE)
class MovementController {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int MAX_PAGE_SIZE = 100;

    private final GetMovementsQuery query;

    MovementController(GetMovementsQuery query) {
        this.query = query;
    }

    /** Newest first; {@code size} is capped at {@value #MAX_PAGE_SIZE}. */
    @GetMapping
    MovementsPageResponse list(@CurrentUser UUID userId,
                               @RequestParam(required = false) String accountNumber,
                               @RequestParam(required = false) String from,
                               @RequestParam(required = false) String to,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size,
                               HttpServletRequest request) {
        MovementCriteriaParser.Parsed parsed = MovementCriteriaParser.parse(userId, accountNumber, from, to,
                request.getParameterValues("entryType"), page, size, MAX_PAGE_SIZE);
        return MovementsPageResponse.from(query.list(parsed.criteria(), parsed.page(), parsed.size()));
    }

    @GetMapping("/summary")
    SummaryResponse summary(@CurrentUser UUID userId,
                            @RequestParam(required = false) String accountNumber,
                            @RequestParam(required = false) String from,
                            @RequestParam(required = false) String to,
                            HttpServletRequest request) {
        MovementCriteriaParser.Parsed parsed = MovementCriteriaParser.parse(userId, accountNumber, from, to,
                request.getParameterValues("entryType"), 0, DEFAULT_PAGE_SIZE, MAX_PAGE_SIZE);
        return SummaryResponse.from(query.summary(parsed.criteria()));
    }
}
