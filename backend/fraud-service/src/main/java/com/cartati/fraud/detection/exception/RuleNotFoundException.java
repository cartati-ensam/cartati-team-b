package com.cartati.fraud.detection.exception;
public class RuleNotFoundException extends RuntimeException {
    public RuleNotFoundException(String code) { super("Unknown rule " + code); }
}
