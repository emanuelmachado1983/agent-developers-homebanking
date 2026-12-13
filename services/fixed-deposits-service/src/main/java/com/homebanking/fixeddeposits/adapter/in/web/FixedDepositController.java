package com.homebanking.fixeddeposits.adapter.in.web;

import com.homebanking.fixeddeposits.application.port.in.CreateFixedDepositCommand;
import com.homebanking.fixeddeposits.application.port.in.CreateFixedDepositUseCase;
import com.homebanking.fixeddeposits.application.port.in.GetFixedDepositsQuery;
import com.homebanking.fixeddeposits.application.port.in.OfferQuery;
import com.homebanking.fixeddeposits.domain.Currency;
import com.homebanking.fixeddeposits.domain.FixedDeposit;
import com.homebanking.fixeddeposits.domain.FixedDepositNotFoundException;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

/**
 * Protected endpoints; the user is {@code X-User-Id}. A deposit the caller cannot see answers exactly like a missing
 * one (404).
 */
@RestController
@RequestMapping(path = "/api/fixed-deposits", produces = MediaType.APPLICATION_JSON_VALUE)
class FixedDepositController {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int MAX_PAGE_SIZE = 100;

    private final CreateFixedDepositUseCase createUseCase;
    private final GetFixedDepositsQuery query;
    private final OfferQuery offer;

    FixedDepositController(CreateFixedDepositUseCase createUseCase, GetFixedDepositsQuery query, OfferQuery offer) {
        this.createUseCase = createUseCase;
        this.query = query;
        this.offer = offer;
    }

    @GetMapping("/rates")
    RatesResponse rates(@CurrentUser UUID userId) {
        return RatesResponse.from(offer.rates());
    }

    @GetMapping("/quote")
    QuoteResponse quote(@CurrentUser UUID userId, @RequestParam(required = false) String currency,
                        @RequestParam(required = false) String amount, @RequestParam(required = false) String termDays) {
        Currency parsedCurrency = Currency.fromCode(currency)
                .orElseThrow(() -> new RequestValidationException("currency", "must be ARS or USD"));
        var parsedAmount = AmountParser.parse(amount);
        int parsedTerm = parseTerm(termDays);
        return QuoteResponse.from(offer.quote(parsedCurrency, parsedAmount, parsedTerm));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<FixedDepositAcceptedResponse> create(@CurrentUser UUID userId,
                                                        @Valid @RequestBody CreateFixedDepositRequest request) {
        FixedDeposit deposit = createUseCase.create(new CreateFixedDepositCommand(userId, request.accountNumber(),
                AmountParser.parse(request.amount()), request.termDays()));
        return ResponseEntity.accepted().location(URI.create("/api/fixed-deposits/" + deposit.id()))
                .body(FixedDepositAcceptedResponse.from(deposit));
    }

    @GetMapping("/{id}")
    FixedDepositResponse get(@CurrentUser UUID userId, @PathVariable String id) {
        return FixedDepositResponse.from(query.getFixedDeposit(userId, parseId(id)));
    }

    /** Newest first; {@code size} is capped at {@value #MAX_PAGE_SIZE}. */
    @GetMapping
    FixedDepositsPageResponse list(@CurrentUser UUID userId, @RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {
        if (page < 0) {
            throw new RequestValidationException("page", "must be greater than or equal to 0");
        }
        if (size < 1) {
            throw new RequestValidationException("size", "must be greater than 0");
        }
        return FixedDepositsPageResponse.from(query.listFixedDeposits(userId, page, Math.min(size, MAX_PAGE_SIZE)));
    }

    private static int parseTerm(String text) {
        if (text == null || !text.matches("^-?[0-9]{1,9}$")) {
            throw new RequestValidationException("termDays", "must be an integer number of days");
        }
        return Integer.parseInt(text);
    }

    /** A malformed id cannot be a deposit: same 404 as an unknown one. */
    private static UUID parseId(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new FixedDepositNotFoundException();
        }
    }
}
