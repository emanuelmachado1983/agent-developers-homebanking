package com.homebanking.payments.adapter.in.web;

import com.homebanking.payments.application.port.in.BillerQuery;
import com.homebanking.payments.application.port.in.CreatePaymentCommand;
import com.homebanking.payments.application.port.in.CreatePaymentUseCase;
import com.homebanking.payments.application.port.in.GetPaymentsQuery;
import com.homebanking.payments.domain.Payment;
import com.homebanking.payments.domain.PaymentNotFoundException;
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
 * Protected endpoints; the user is {@code X-User-Id}. A payment the caller cannot see answers exactly like a missing
 * one (404).
 */
@RestController
@RequestMapping(path = "/api/payments", produces = MediaType.APPLICATION_JSON_VALUE)
class PaymentController {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int MAX_PAGE_SIZE = 100;

    private final CreatePaymentUseCase createUseCase;
    private final GetPaymentsQuery query;
    private final BillerQuery billerQuery;

    PaymentController(CreatePaymentUseCase createUseCase, GetPaymentsQuery query, BillerQuery billerQuery) {
        this.createUseCase = createUseCase;
        this.query = query;
        this.billerQuery = billerQuery;
    }

    @GetMapping("/billers")
    BillersResponse billers(@CurrentUser UUID userId) {
        return BillersResponse.from(billerQuery.billers());
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<PaymentAcceptedResponse> create(@CurrentUser UUID userId,
                                                   @Valid @RequestBody CreatePaymentRequest request) {
        Payment payment = createUseCase.create(new CreatePaymentCommand(userId, request.accountNumber(),
                request.billerId(), request.customerReference(), AmountParser.parse(request.amount())));
        return ResponseEntity.accepted().location(URI.create("/api/payments/" + payment.id()))
                .body(PaymentAcceptedResponse.from(payment));
    }

    @GetMapping("/{id}")
    PaymentResponse get(@CurrentUser UUID userId, @PathVariable String id) {
        return PaymentResponse.from(query.getPayment(userId, parseId(id)));
    }

    /** Newest first; {@code size} is capped at {@value #MAX_PAGE_SIZE}. */
    @GetMapping
    PaymentsPageResponse list(@CurrentUser UUID userId, @RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {
        if (page < 0) {
            throw new RequestValidationException("page", "must be greater than or equal to 0");
        }
        if (size < 1) {
            throw new RequestValidationException("size", "must be greater than 0");
        }
        return PaymentsPageResponse.from(query.listPayments(userId, page, Math.min(size, MAX_PAGE_SIZE)));
    }

    /** A malformed id cannot be a payment: same 404 as an unknown one. */
    private static UUID parseId(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new PaymentNotFoundException();
        }
    }
}
