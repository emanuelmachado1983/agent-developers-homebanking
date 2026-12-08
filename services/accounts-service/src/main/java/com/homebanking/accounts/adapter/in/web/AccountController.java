package com.homebanking.accounts.adapter.in.web;

import com.homebanking.accounts.application.port.in.CashOperationCommand;
import com.homebanking.accounts.application.port.in.CashOperationUseCase;
import com.homebanking.accounts.application.port.in.GetAccountsQuery;
import com.homebanking.accounts.application.port.in.OpenAccountUseCase;
import com.homebanking.accounts.domain.Account;
import com.homebanking.accounts.domain.AccountType;
import com.homebanking.accounts.domain.Currency;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/**
 * Protected endpoints; the user is {@code X-User-Id}. Another user's account answers exactly like a missing one (404).
 */
@RestController
@RequestMapping(path = "/api/accounts", produces = MediaType.APPLICATION_JSON_VALUE)
class AccountController {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int MAX_PAGE_SIZE = 100;

    private final OpenAccountUseCase openAccountUseCase;
    private final GetAccountsQuery getAccountsQuery;
    private final CashOperationUseCase cashOperationUseCase;

    AccountController(OpenAccountUseCase openAccountUseCase, GetAccountsQuery getAccountsQuery,
                      CashOperationUseCase cashOperationUseCase) {
        this.openAccountUseCase = openAccountUseCase;
        this.getAccountsQuery = getAccountsQuery;
        this.cashOperationUseCase = cashOperationUseCase;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<AccountResponse> open(@CurrentUser UUID userId, @Valid @RequestBody OpenAccountRequest request) {
        Account account = openAccountUseCase.open(userId, AccountType.valueOf(request.type()),
                Currency.valueOf(request.currency()));
        return ResponseEntity.created(URI.create("/api/accounts/" + account.accountNumber()))
                .body(AccountResponse.from(account));
    }

    @GetMapping
    List<AccountResponse> list(@CurrentUser UUID userId) {
        return getAccountsQuery.listAccounts(userId).stream().map(AccountResponse::from).toList();
    }

    @GetMapping("/{accountNumber}")
    AccountResponse get(@CurrentUser UUID userId, @PathVariable String accountNumber) {
        return AccountResponse.from(getAccountsQuery.getAccount(userId, accountNumber));
    }

    /** Newest first; {@code size} is capped at {@value #MAX_PAGE_SIZE}. */
    @GetMapping("/{accountNumber}/entries")
    EntriesPageResponse entries(@CurrentUser UUID userId, @PathVariable String accountNumber,
                                @RequestParam(defaultValue = "0") int page,
                                @RequestParam(defaultValue = "" + DEFAULT_PAGE_SIZE) int size) {
        if (page < 0) {
            throw new RequestValidationException("page", "must be greater than or equal to 0");
        }
        if (size < 1) {
            throw new RequestValidationException("size", "must be greater than 0");
        }
        return EntriesPageResponse.from(
                getAccountsQuery.listEntries(userId, accountNumber, page, Math.min(size, MAX_PAGE_SIZE)));
    }

    @PostMapping(path = "/{accountNumber}/deposits", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    EntryResponse deposit(@CurrentUser UUID userId, @PathVariable String accountNumber,
                          @Valid @RequestBody MoneyRequest request) {
        return EntryResponse.from(cashOperationUseCase.deposit(command(userId, accountNumber, request)));
    }

    @PostMapping(path = "/{accountNumber}/withdrawals", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    EntryResponse withdraw(@CurrentUser UUID userId, @PathVariable String accountNumber,
                           @Valid @RequestBody MoneyRequest request) {
        return EntryResponse.from(cashOperationUseCase.withdraw(command(userId, accountNumber, request)));
    }

    private static CashOperationCommand command(UUID userId, String accountNumber, MoneyRequest request) {
        return new CashOperationCommand(userId, accountNumber, AmountParser.parse(request.amount()),
                request.description());
    }
}
