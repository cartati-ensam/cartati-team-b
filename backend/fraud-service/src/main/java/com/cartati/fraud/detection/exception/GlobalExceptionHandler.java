package com.cartati.fraud.detection.exception;

import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> validation(MethodArgumentNotValidException ex) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
            .map(f -> f.getField() + " " + f.getDefaultMessage()).findFirst().orElse("invalid request");
        return problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Requête invalide", detail);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, InvalidRuleException.class})
    ResponseEntity<ProblemDetail> malformed(Exception ex) {
        boolean rule = ex instanceof InvalidRuleException;
        return problem(HttpStatus.BAD_REQUEST, rule ? "VALIDATION_ERROR" : "MALFORMED_REQUEST",
            "Requête invalide", rule ? ex.getMessage() : "unreadable body");
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    ResponseEntity<ProblemDetail> conflict(IdempotencyConflictException ex) {
        return problem(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
            "Identifiant déjà utilisé avec d'autres données", ex.getMessage());
    }

    @ExceptionHandler(RuleNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(RuleNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "NOT_FOUND", "Règle inconnue", ex.getMessage());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception ex) {
        if (ex instanceof org.springframework.web.ErrorResponse er) {
            HttpStatus s = HttpStatus.valueOf(er.getStatusCode().value());
            String code = s == HttpStatus.NOT_FOUND ? "NOT_FOUND" : "VALIDATION_ERROR";
            return problem(s, code, "Requête invalide", s.getReasonPhrase());
        }
        log.error("unexpected error", ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Erreur interne", "unexpected error");
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String title, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(title);
        pd.setType(URI.create("https://cartati/errors/" + code.toLowerCase().replace('_', '-')));
        pd.setProperty("code", code);
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(pd);
    }
}
