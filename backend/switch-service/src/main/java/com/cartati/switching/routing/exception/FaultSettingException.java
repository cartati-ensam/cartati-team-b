package com.cartati.switching.routing.exception;

/** A fault-mode request is syntactically valid HTTP but violates the contract rules. */
public class FaultSettingException extends RuntimeException {

    public FaultSettingException(String message) {
        super(message);
    }
}
