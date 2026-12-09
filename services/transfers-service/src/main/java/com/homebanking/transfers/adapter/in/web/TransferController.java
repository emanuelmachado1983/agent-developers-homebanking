package com.homebanking.transfers.adapter.in.web;

import com.homebanking.transfers.application.port.in.GetTransfersQuery;
import com.homebanking.transfers.application.port.in.StartTransferCommand;
import com.homebanking.transfers.application.port.in.StartTransferUseCase;
import com.homebanking.transfers.domain.Transfer;
import com.homebanking.transfers.domain.TransferNotFoundException;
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
 * Protected endpoints; the user is {@code X-User-Id}. A transfer the caller cannot see answers exactly like a missing
 * one (404).
 */
@RestController
@RequestMapping(path = "/api/transfers", produces = MediaType.APPLICATION_JSON_VALUE)
class TransferController {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int MAX_PAGE_SIZE = 100;

    private final StartTransferUseCase startTransferUseCase;
    private final GetTransfersQuery getTransfersQuery;

    TransferController(StartTransferUseCase startTransferUseCase, GetTransfersQuery getTransfersQuery) {
        this.startTransferUseCase = startTransferUseCase;
        this.getTransfersQuery = getTransfersQuery;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<TransferAcceptedResponse> start(@CurrentUser UUID userId,
                                                   @Valid @RequestBody CreateTransferRequest request) {
        Transfer transfer = startTransferUseCase.start(new StartTransferCommand(userId,
                request.sourceAccountNumber(), request.destinationAccountNumber(),
                AmountParser.parse(request.amount()), request.description()));
        return ResponseEntity.accepted().location(URI.create("/api/transfers/" + transfer.id()))
                .body(TransferAcceptedResponse.from(transfer));
    }

    @GetMapping("/{id}")
    TransferResponse get(@CurrentUser UUID userId, @PathVariable String id) {
        return TransferResponse.from(getTransfersQuery.getTransfer(userId, parseId(id)));
    }

    /** Newest first; {@code size} is capped at {@value #MAX_PAGE_SIZE}. */
    @GetMapping
    TransfersPageResponse list(@CurrentUser UUID userId, @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {
        if (page < 0) {
            throw new RequestValidationException("page", "must be greater than or equal to 0");
        }
        if (size < 1) {
            throw new RequestValidationException("size", "must be greater than 0");
        }
        return TransfersPageResponse.from(
                getTransfersQuery.listTransfers(userId, page, Math.min(size, MAX_PAGE_SIZE)));
    }

    /** A malformed id cannot be a transfer: same 404 as an unknown one. */
    private static UUID parseId(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new TransferNotFoundException();
        }
    }
}
