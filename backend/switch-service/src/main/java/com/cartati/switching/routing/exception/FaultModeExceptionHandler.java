package com.cartati.switching.routing.exception;

import com.cartati.switching.routing.web.FaultModeController;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Error responses specific to the fault-mode administration contract. */
@RestControllerAdvice(assignableTypes = FaultModeController.class)
public class FaultModeExceptionHandler {

    @ExceptionHandler(FaultSettingException.class)
    ResponseEntity<ProblemBody> invalidFaultSetting(FaultSettingException exception) {
        return faultProblem(exception.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemBody> invalidRequest(MethodArgumentNotValidException exception) {
        String detail = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .orElse("Request validation failed");
        return faultProblem(detail);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemBody> invalidPathVariable(MethodArgumentTypeMismatchException exception) {
        return faultProblem("Invalid value for " + exception.getName());
    }

    private static ResponseEntity<ProblemBody> faultProblem(String detail) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new ProblemBody(
                        "https://cartati/errors/invalid-fault-setting",
                        "Paramètre du mode panne invalide",
                        HttpStatus.BAD_REQUEST.value(),
                        detail,
                        "INVALID_FAULT_SETTING",
                        null));
    }
}
