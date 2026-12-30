package com.cartati.fraud.token.exception;

import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "com.cartati.fraud.token")
public class TokenExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(TokenExceptionHandler.class);

    @ExceptionHandler(TokenException.class)
    ResponseEntity<TokenProblem> business(TokenException ex) {
        return problem(ex.status(), ex.code(), ex.title(), ex.getMessage(), ex.transactionId());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<TokenProblem> validation(MethodArgumentNotValidException ex) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
            .map(f -> f.getField() + " " + f.getDefaultMessage()).findFirst().orElse("invalid request");
        return problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Requête invalide", detail, null);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<TokenProblem> unreadable(HttpMessageNotReadableException ex) {
        return problem(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "Requête invalide", "unreadable body", null);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<TokenProblem> unexpected(Exception ex) {
        if (ex instanceof ErrorResponse er) {
            HttpStatus s = HttpStatus.valueOf(er.getStatusCode().value());
            return problem(s, s == HttpStatus.NOT_FOUND ? "NOT_FOUND" : "VALIDATION_ERROR", "Requête invalide", s.getReasonPhrase(), null);
        }
        log.error("unexpected error in token module ({})", ex.getClass().getSimpleName());   // le message interne n'est jamais renvoyé ni loggé
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Erreur interne", "unexpected error", null);
    }

    private static ResponseEntity<TokenProblem> problem(HttpStatus status, String code, String title, String detail, UUID tx) {
        TokenProblem body = new TokenProblem("https://cartati/errors/" + code.toLowerCase().replace('_', '-'),
            title, status.value(), detail, code, tx);
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
    }
}
