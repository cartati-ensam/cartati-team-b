package com.cartati.switching.routing.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(IdempotencyConflictException.class)
    ResponseEntity<ProblemBody> conflict(IdempotencyConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemBody(
                        "https://cartati/errors/idempotency-conflict",
                        "Identifiant déjà utilisé avec d'autres données",
                        HttpStatus.CONFLICT.value(),
                        exception.getMessage(),
                        "IDEMPOTENCY_CONFLICT",
                        exception.getTransactionId()));
    }

}
