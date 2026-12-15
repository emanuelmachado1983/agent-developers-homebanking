package com.homebanking.loans.adapter.in.web;

import com.homebanking.loans.application.port.in.CreateLoanCommand;
import com.homebanking.loans.application.port.in.CreateLoanUseCase;
import com.homebanking.loans.application.port.in.GetLoansQuery;
import com.homebanking.loans.application.port.in.OfferQuery;
import com.homebanking.loans.domain.Loan;
import com.homebanking.loans.domain.LoanNotFoundException;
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
import java.time.Clock;
import java.util.UUID;

/**
 * Protected endpoints; the user is {@code X-User-Id}. A loan the caller cannot see answers exactly like a missing one
 * (404).
 */
@RestController
@RequestMapping(path = "/api/loans", produces = MediaType.APPLICATION_JSON_VALUE)
class LoanController {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int MAX_PAGE_SIZE = 100;

    private final CreateLoanUseCase createUseCase;
    private final GetLoansQuery query;
    private final OfferQuery offer;
    private final Clock clock;

    LoanController(CreateLoanUseCase createUseCase, GetLoansQuery query, OfferQuery offer, Clock clock) {
        this.createUseCase = createUseCase;
        this.query = query;
        this.offer = offer;
        this.clock = clock;
    }

    @GetMapping("/offer")
    OfferResponse offer(@CurrentUser UUID userId) {
        return OfferResponse.from(offer.offer());
    }

    @GetMapping("/quote")
    QuoteResponse quote(@CurrentUser UUID userId, @RequestParam(required = false) String amount,
                        @RequestParam(required = false) String termMonths) {
        var parsedAmount = AmountParser.parse(amount);
        int parsedTerm = parseTerm(termMonths);
        return QuoteResponse.from(offer.quote(parsedAmount, parsedTerm));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<LoanAcceptedResponse> create(@CurrentUser UUID userId,
                                                @Valid @RequestBody CreateLoanRequest request) {
        Loan loan = createUseCase.create(new CreateLoanCommand(userId, request.accountNumber(),
                AmountParser.parse(request.amount()), request.termMonths()));
        return ResponseEntity.accepted().location(URI.create("/api/loans/" + loan.id()))
                .body(LoanAcceptedResponse.from(loan));
    }

    @GetMapping("/{id}")
    LoanDetailResponse get(@CurrentUser UUID userId, @PathVariable String id) {
        return LoanDetailResponse.from(query.getLoan(userId, parseId(id)), clock.instant());
    }

    /** Newest first; {@code size} is capped at {@value #MAX_PAGE_SIZE}. */
    @GetMapping
    LoansPageResponse list(@CurrentUser UUID userId, @RequestParam(defaultValue = "0") int page,
                           @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {
        if (page < 0) {
            throw new RequestValidationException("page", "must be greater than or equal to 0");
        }
        if (size < 1) {
            throw new RequestValidationException("size", "must be greater than 0");
        }
        return LoansPageResponse.from(query.listLoans(userId, page, Math.min(size, MAX_PAGE_SIZE)), clock.instant());
    }

    private static int parseTerm(String text) {
        if (text == null || !text.matches("^-?[0-9]{1,9}$")) {
            throw new RequestValidationException("termMonths", "must be an integer number of months");
        }
        return Integer.parseInt(text);
    }

    /** A malformed id cannot be a loan: same 404 as an unknown one. */
    private static UUID parseId(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new LoanNotFoundException();
        }
    }
}
