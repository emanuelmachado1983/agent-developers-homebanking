package com.homebanking.loans.adapter.in.web;

import com.homebanking.loans.domain.AccountNotFoundException;
import com.homebanking.loans.domain.InvalidAmountException;
import com.homebanking.loans.domain.AmountBelowMinimumException;
import com.homebanking.loans.domain.ActiveLoanExistsException;
import com.homebanking.loans.domain.AmountAboveMaximumException;
import com.homebanking.loans.domain.CurrencyNotSupportedException;
import com.homebanking.loans.domain.LoanNotFoundException;
import com.homebanking.loans.domain.TermNotOfferedException;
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
    ResponseEntity<ProblemDetail> accountNotFound(AccountNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Account not found", "Account not found", "ACCOUNT_NOT_FOUND");
    }

    @ExceptionHandler(LoanNotFoundException.class)
    ResponseEntity<ProblemDetail> loanNotFound(LoanNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Loan not found", "Loan not found", "LOAN_NOT_FOUND");
    }

    @ExceptionHandler(CurrencyNotSupportedException.class)
    ResponseEntity<ProblemDetail> currencyNotSupported(CurrencyNotSupportedException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Currency not supported",
                "Loans are only available in ARS", "CURRENCY_NOT_SUPPORTED");
    }

    @ExceptionHandler(AmountAboveMaximumException.class)
    ResponseEntity<ProblemDetail> amountAboveMaximum(AmountAboveMaximumException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Amount above maximum",
                "The amount is above the maximum for a loan", "AMOUNT_ABOVE_MAXIMUM");
    }

    @ExceptionHandler(ActiveLoanExistsException.class)
    ResponseEntity<ProblemDetail> activeLoanExists(ActiveLoanExistsException e) {
        return problem(HttpStatus.CONFLICT, "Active loan exists",
                "The user already has a loan that is not finished", "ACTIVE_LOAN_EXISTS");
    }

    @ExceptionHandler(TermNotOfferedException.class)
    ResponseEntity<ProblemDetail> termNotOffered(TermNotOfferedException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Term not offered",
                "The requested term is not one of the offered terms", "TERM_NOT_OFFERED");
    }

    @ExceptionHandler(AmountBelowMinimumException.class)
    ResponseEntity<ProblemDetail> amountBelowMinimum(AmountBelowMinimumException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Amount below minimum",
                "The amount is below the minimum for a loan", "AMOUNT_BELOW_MINIMUM");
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
