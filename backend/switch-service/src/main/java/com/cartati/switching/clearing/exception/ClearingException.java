package com.cartati.switching.clearing.exception;

import java.time.LocalDate;
import org.springframework.http.HttpStatus;

public class ClearingException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final String title;

    private ClearingException(HttpStatus status, String code, String title, String detail) {
        super(detail);
        this.status = status;
        this.code = code;
        this.title = title;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
    public String title() { return title; }

    public static ClearingException invalidDate(String detail) {
        return new ClearingException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Requête invalide", detail);
    }

    public static ClearingException fileNotFound(LocalDate date) {
        return new ClearingException(HttpStatus.NOT_FOUND, "CLEARING_FILE_NOT_FOUND",
            "Fichier de compensation inconnu", "no clearing file for " + date);
    }
}
