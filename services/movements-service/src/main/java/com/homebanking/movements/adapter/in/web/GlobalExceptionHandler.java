package com.homebanking.movements.adapter.in.web;

import com.homebanking.movements.domain.AccountNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.net.URI;
import java.util.List;
import java.util.Map;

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

    @ExceptionHandler(UnauthorizedException.class)
    ResponseEntity<ProblemDetail> unauthorized(UnauthorizedException e) {
        return problem(HttpStatus.UNAUTHORIZED, "Unauthorized", "Authentication is required", "UNAUTHORIZED");
    }

    @ExceptionHandler(AccountNotFoundException.class)
    ResponseEntity<ProblemDetail> accountNotFound(AccountNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Account not found", "Account not found", "ACCOUNT_NOT_FOUND");
    }

    @ExceptionHandler(RequestValidationException.class)
    ResponseEntity<ProblemDetail> requestValidation(RequestValidationException e) {
        return validationProblem("One or more parameters are invalid", e.violations());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> typeMismatch(MethodArgumentTypeMismatchException e) {
        return validationProblem("One or more parameters are invalid",
                List.of(new RequestValidationException.Violation(e.getName(), "has an invalid value")));
    }

    /**
     * Spring MVC exceptions (unknown path, wrong method, ...) keep their status; anything else is a 500 without
     * details. Only the exception type is logged.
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

    private static ResponseEntity<ProblemDetail> validationProblem(String detail,
                                                                   List<RequestValidationException.Violation> violations) {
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
