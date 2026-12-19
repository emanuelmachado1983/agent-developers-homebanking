package com.homebanking.cards.adapter.in.web;

import com.homebanking.cards.domain.AccountNotFoundException;
import com.homebanking.cards.domain.ArsAccountRequiredException;
import com.homebanking.cards.domain.CardAlreadyExistsException;
import com.homebanking.cards.domain.AmountTooLowForInstallmentsException;
import com.homebanking.cards.domain.CardBlockedException;
import com.homebanking.cards.domain.CardNotFoundException;
import com.homebanking.cards.domain.CardPaymentNotFoundException;
import com.homebanking.cards.domain.CurrencyNotSupportedException;
import com.homebanking.cards.domain.InstallmentsNotOfferedException;
import com.homebanking.cards.domain.InsufficientCreditException;
import com.homebanking.cards.domain.InvalidAmountException;
import com.homebanking.cards.domain.MerchantNotFoundException;
import com.homebanking.cards.domain.NothingToPayException;
import com.homebanking.cards.domain.PaymentExceedsBalanceException;
import com.homebanking.cards.domain.PaymentInProgressException;
import com.homebanking.cards.domain.StatementNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import tools.jackson.core.JacksonException;

import java.net.URI;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The service's only error mapper: RFC 7807 {@link ProblemDetail} with an {@code errorCode} (docs/CONVENTIONS.md).
 * Never includes stack traces, SQL, class names or rejected values.
 */
@RestControllerAdvice
class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    static final String ERROR_CODE = "errorCode";
    static final String ERRORS = "errors";
    private static final URI BLANK_TYPE = URI.create("about:blank");
    private static final int MAX_CAUSE_DEPTH = 16;

    record FieldViolation(String field, String message) {
    }

    @ExceptionHandler(UnauthorizedException.class)
    ResponseEntity<ProblemDetail> unauthorized(UnauthorizedException e) {
        return problem(HttpStatus.UNAUTHORIZED, "Unauthorized", "Authentication is required", "UNAUTHORIZED");
    }

    @ExceptionHandler(AccountNotFoundException.class)
    ResponseEntity<ProblemDetail> accountNotFoundException(AccountNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Account not found", "Account not found", "ACCOUNT_NOT_FOUND");
    }

    @ExceptionHandler(CardNotFoundException.class)
    ResponseEntity<ProblemDetail> cardNotFoundException(CardNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Card not found", "Card not found", "CARD_NOT_FOUND");
    }

    @ExceptionHandler(CardPaymentNotFoundException.class)
    ResponseEntity<ProblemDetail> cardPaymentNotFoundException(CardPaymentNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Card payment not found", "Card payment not found", "CARD_PAYMENT_NOT_FOUND");
    }

    @ExceptionHandler(StatementNotFoundException.class)
    ResponseEntity<ProblemDetail> statementNotFoundException(StatementNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Statement not found", "Statement not found", "STATEMENT_NOT_FOUND");
    }

    @ExceptionHandler(CardAlreadyExistsException.class)
    ResponseEntity<ProblemDetail> cardAlreadyExistsException(CardAlreadyExistsException e) {
        return problem(HttpStatus.CONFLICT, "Card already exists", "The user already has a card", "CARD_ALREADY_EXISTS");
    }

    @ExceptionHandler(PaymentInProgressException.class)
    ResponseEntity<ProblemDetail> paymentInProgressException(PaymentInProgressException e) {
        return problem(HttpStatus.CONFLICT, "Payment in progress", "Another payment of the card is still pending", "PAYMENT_IN_PROGRESS");
    }

    @ExceptionHandler(ArsAccountRequiredException.class)
    ResponseEntity<ProblemDetail> arsAccountRequiredException(ArsAccountRequiredException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "ARS account required", "An ARS account is required to get a card", "ARS_ACCOUNT_REQUIRED");
    }

    @ExceptionHandler(MerchantNotFoundException.class)
    ResponseEntity<ProblemDetail> merchantNotFoundException(MerchantNotFoundException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Merchant not found", "The merchant is not in the catalog", "MERCHANT_NOT_FOUND");
    }

    @ExceptionHandler(InstallmentsNotOfferedException.class)
    ResponseEntity<ProblemDetail> installmentsNotOfferedException(InstallmentsNotOfferedException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Installments not offered", "The number of installments is not offered", "INSTALLMENTS_NOT_OFFERED");
    }

    @ExceptionHandler(AmountTooLowForInstallmentsException.class)
    ResponseEntity<ProblemDetail> amountTooLowForInstallmentsException(AmountTooLowForInstallmentsException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Amount too low for installments", "In installments the amount must be at least 1.00 per installment", "AMOUNT_TOO_LOW_FOR_INSTALLMENTS");
    }

    @ExceptionHandler(CardBlockedException.class)
    ResponseEntity<ProblemDetail> cardBlockedException(CardBlockedException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Card blocked", "The card rejects purchases until the overdue minimum is paid", "CARD_BLOCKED");
    }

    @ExceptionHandler(InsufficientCreditException.class)
    ResponseEntity<ProblemDetail> insufficientCreditException(InsufficientCreditException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Insufficient credit", "The amount is above the available credit", "INSUFFICIENT_CREDIT");
    }

    @ExceptionHandler(CurrencyNotSupportedException.class)
    ResponseEntity<ProblemDetail> currencyNotSupportedException(CurrencyNotSupportedException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Currency not supported", "Cards are only paid from ARS accounts", "CURRENCY_NOT_SUPPORTED");
    }

    @ExceptionHandler(NothingToPayException.class)
    ResponseEntity<ProblemDetail> nothingToPayException(NothingToPayException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Nothing to pay", "The card has no statement balance to pay", "NOTHING_TO_PAY");
    }

    @ExceptionHandler(PaymentExceedsBalanceException.class)
    ResponseEntity<ProblemDetail> paymentExceedsBalanceException(PaymentExceedsBalanceException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Payment exceeds balance", "The amount is above the outstanding balance of the last statement", "PAYMENT_EXCEEDS_BALANCE");
    }

    @ExceptionHandler(RequestValidationException.class)
    ResponseEntity<ProblemDetail> requestValidation(RequestValidationException e) {
        return validationProblem("One or more fields are invalid",
                List.of(new FieldViolation(e.field(), e.getMessage())));
    }

    @ExceptionHandler(InvalidAmountException.class)
    ResponseEntity<ProblemDetail> invalidAmount(InvalidAmountException e) {
        return validationProblem("One or more fields are invalid",
                List.of(new FieldViolation(AmountParser.FIELD, e.getMessage())));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> invalidBody(MethodArgumentNotValidException e) {
        List<FieldViolation> violations = e.getBindingResult().getFieldErrors().stream()
                .map(GlobalExceptionHandler::violation)
                .toList();
        return validationProblem("One or more fields are invalid", violations);
    }

    /** Malformed JSON or a field of the wrong JSON type (e.g. an amount sent as a number): field name only. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadableBody(HttpMessageNotReadableException e) {
        String field = jsonField(e);
        return field == null
                ? validationProblem("Request body is missing or malformed", List.of())
                : validationProblem("One or more fields are invalid",
                List.of(new FieldViolation(field, "has an invalid value or type (amounts must be JSON strings)")));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> typeMismatch(MethodArgumentTypeMismatchException e) {
        return validationProblem("One or more parameters are invalid",
                List.of(new FieldViolation(e.getName(), "has an invalid value")));
    }

    /**
     * Spring MVC exceptions (unknown path, wrong method, unsupported media type, ...) keep their status; anything
     * else is a 500 without details. Only the exception type is logged.
     */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> other(Exception e) {
        if (e instanceof ErrorResponse errorResponse) {
            HttpStatusCode status = errorResponse.getStatusCode();
            if (status.value() == HttpStatus.BAD_REQUEST.value()) {
                return validationProblem("The request is invalid", List.of());
            }
            HttpStatus known = HttpStatus.resolve(status.value());
            String title = known != null ? known.getReasonPhrase() : "Error";
            return problem(status, title, title, errorCodeFor(status));
        }
        log.error("Unhandled exception type={}", e.getClass().getName());
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error", "An unexpected error occurred",
                "INTERNAL_ERROR");
    }

    private static FieldViolation violation(FieldError error) {
        return new FieldViolation(error.getField(),
                error.getDefaultMessage() == null ? "is invalid" : error.getDefaultMessage());
    }

    /** The top-level JSON property the parser failed on, if any (never the value). */
    private static String jsonField(Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        int depth = 0;
        for (Throwable t = failure; t != null && depth < MAX_CAUSE_DEPTH && seen.add(t); t = t.getCause(), depth++) {
            if (t instanceof JacksonException jackson && !jackson.getPath().isEmpty()) {
                String name = jackson.getPath().getFirst().getPropertyName();
                if (name != null && name.matches("[A-Za-z]{1,40}")) {
                    return name;
                }
            }
        }
        return null;
    }

    private static String errorCodeFor(HttpStatusCode status) {
        return switch (status.value()) {
            case 401 -> "UNAUTHORIZED";
            case 404 -> "NOT_FOUND";
            case 405 -> "METHOD_NOT_ALLOWED";
            case 406 -> "NOT_ACCEPTABLE";
            case 415 -> "UNSUPPORTED_MEDIA_TYPE";
            default -> status.is4xxClientError() ? "BAD_REQUEST" : "INTERNAL_ERROR";
        };
    }

    private static ResponseEntity<ProblemDetail> validationProblem(String detail, List<FieldViolation> violations) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        body.setType(BLANK_TYPE);
        body.setTitle("Validation error");
        body.setProperty(ERROR_CODE, "VALIDATION_ERROR");
        body.setProperty(ERRORS, violations.stream()
                .map(v -> Map.of("field", v.field(), "message", v.message()))
                .toList());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatusCode status, String title, String detail,
                                                         String errorCode) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
        body.setType(BLANK_TYPE);
        body.setTitle(title);
        body.setProperty(ERROR_CODE, errorCode);
        return ResponseEntity.status(status).body(body);
    }
}
