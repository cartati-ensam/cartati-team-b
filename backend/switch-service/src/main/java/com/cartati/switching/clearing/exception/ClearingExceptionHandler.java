package com.cartati.switching.clearing.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(basePackages = "com.cartati.switching.clearing")
public class ClearingExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ClearingExceptionHandler.class);

    @ExceptionHandler(ClearingException.class)
    ResponseEntity<ClearingProblem> business(ClearingException ex) {
        return problem(ex.status(), ex.code(), ex.title(), ex.getMessage());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ClearingProblem> badParameter(MethodArgumentTypeMismatchException ex) {
        return problem(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Requête invalide",
            "parameter " + ex.getName() + " must be a date (YYYY-MM-DD)");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ClearingProblem> unexpected(Exception ex) {
        if (ex instanceof ErrorResponse er) {
            HttpStatus s = HttpStatus.valueOf(er.getStatusCode().value());
            return problem(s, s == HttpStatus.NOT_FOUND ? "NOT_FOUND" : "VALIDATION_ERROR", "Requête invalide", s.getReasonPhrase());
        }
        log.error("unexpected error in clearing module ({})", ex.getClass().getSimpleName());   // le message interne n'est jamais renvoyé ni loggé
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Erreur interne", "unexpected error");
    }

    private static ResponseEntity<ClearingProblem> problem(HttpStatus status, String code, String title, String detail) {
        ClearingProblem body = new ClearingProblem("https://cartati/errors/" + code.toLowerCase().replace('_', '-'),
            title, status.value(), detail, code);
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
    }
}
