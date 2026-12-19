package com.cartati.switching.routing.exception;

import org.springframework.web.client.RestClientException;

/** Indicates that the issuer authorization call exceeded the switch budget. */
public class IssuerAuthorizationTimeoutException extends RestClientException {

    public IssuerAuthorizationTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
