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

    @ExceptionHandler(UnknownTransactionException.class)
    ResponseEntity<ProblemBody> notFound(UnknownTransactionException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemBody(
                        "https://cartati/errors/not-found",
                        "Transaction introuvable",
                        HttpStatus.NOT_FOUND.value(),
                        exception.getMessage(),
                        "NOT_FOUND",
                        exception.getTransactionId()));
    }

    @ExceptionHandler(InvalidStatusTransitionException.class)
    ResponseEntity<ProblemBody> invalidStatus(InvalidStatusTransitionException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemBody(
                        "https://cartati/errors/invalid-status-transition",
                        "Transition de statut invalide",
                        HttpStatus.CONFLICT.value(),
                        exception.getMessage(),
                        "INVALID_STATUS_TRANSITION",
                        exception.getTransactionId()));
    }

    @ExceptionHandler(InvalidRefundStatusException.class)
    ResponseEntity<ProblemBody> invalidRefundStatus(InvalidRefundStatusException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemBody(
                        "https://cartati/errors/invalid-status-transition",
                        "Remboursement impossible",
                        HttpStatus.CONFLICT.value(),
                        exception.getMessage(),
                        "INVALID_STATUS_TRANSITION",
                        exception.getTransactionId()));
    }

    @ExceptionHandler(RefundExceedsPaymentException.class)
    ResponseEntity<ProblemBody> refundExceedsPayment(RefundExceedsPaymentException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemBody(
                        "https://cartati/errors/refund-exceeds-payment",
                        "Remboursement trop élevé",
                        HttpStatus.CONFLICT.value(),
                        exception.getMessage(),
                        "REFUND_EXCEEDS_PAYMENT",
                        exception.getTransactionId()));
    }

    @ExceptionHandler(IssuerRefundRejectedException.class)
    ResponseEntity<ProblemBody> issuerRefundRejected(IssuerRefundRejectedException exception) {
        HttpStatus status = HttpStatus.resolve(exception.getStatus());
        if (status == null || !status.isError()) {
            status = HttpStatus.CONFLICT;
        }
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemBody(
                        "https://cartati/errors/" + exception.getCode().toLowerCase().replace('_', '-'),
                        "Remboursement refusé par l'émetteur",
                        status.value(),
                        exception.getMessage(),
                        exception.getCode(),
                        exception.getTransactionId()));
    }

}
