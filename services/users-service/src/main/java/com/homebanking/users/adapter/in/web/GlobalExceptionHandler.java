package com.homebanking.users.adapter.in.web;

import com.homebanking.users.domain.DniAlreadyExistsException;
import com.homebanking.users.domain.EmailAlreadyExistsException;
import com.homebanking.users.domain.FieldViolation;
import com.homebanking.users.domain.InvalidCredentialsException;
import com.homebanking.users.domain.UserNotFoundException;
import com.homebanking.users.domain.ValidationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * The service's only error mapper: RFC 7807 {@link ProblemDetail} with an {@code errorCode} (docs/CONVENTIONS.md).
 * Never includes stack traces, SQL, class names, rejected values (passwords, DNI) or tokens.
 */
@RestControllerAdvice
class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    static final String ERROR_CODE = "errorCode";
    static final String ERRORS = "errors";
    private static final URI BLANK_TYPE = URI.create("about:blank");

    @ExceptionHandler(ValidationException.class)
    ResponseEntity<ProblemDetail> validation(ValidationException e) {
        return validationProblem("One or more fields are invalid", e.violations());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadableBody(HttpMessageNotReadableException e) {
        return validationProblem("Request body is missing or malformed", List.of());
    }

    @ExceptionHandler(EmailAlreadyExistsException.class)
    ResponseEntity<ProblemDetail> emailAlreadyExists(EmailAlreadyExistsException e) {
        return problem(HttpStatus.CONFLICT, "Email already exists", "The email is already registered",
                "EMAIL_ALREADY_EXISTS");
    }

    @ExceptionHandler(DniAlreadyExistsException.class)
    ResponseEntity<ProblemDetail> dniAlreadyExists(DniAlreadyExistsException e) {
        return problem(HttpStatus.CONFLICT, "DNI already exists", "The DNI is already registered",
                "DNI_ALREADY_EXISTS");
    }

    /**
     * Same body whether the email does not exist, the password is wrong or the password is too long for BCrypt
     * (AC-001-08, D-001-02, D-001-03).
     */
    @ExceptionHandler(InvalidCredentialsException.class)
    ResponseEntity<ProblemDetail> invalidCredentials(InvalidCredentialsException e) {
        return problem(HttpStatus.UNAUTHORIZED, "Invalid credentials", "Invalid email or password",
                "UNAUTHORIZED");
    }

    @ExceptionHandler(MissingUserIdException.class)
    ResponseEntity<ProblemDetail> missingUserId(MissingUserIdException e) {
        return problem(HttpStatus.UNAUTHORIZED, "Unauthorized", "Authentication is required", "UNAUTHORIZED");
    }

    @ExceptionHandler(UserNotFoundException.class)
    ResponseEntity<ProblemDetail> userNotFound(UserNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "User not found", "User not found", "USER_NOT_FOUND");
    }

    /**
     * Spring MVC exceptions (unknown path, wrong method, unsupported media type, ...) keep their status; anything
     * else is a 500 without details. Only the exception type is logged: messages may contain request data (e.g. a
     * duplicated DNI in a constraint violation).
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
