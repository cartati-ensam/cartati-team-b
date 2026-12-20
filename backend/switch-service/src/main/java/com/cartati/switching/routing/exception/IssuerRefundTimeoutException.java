package com.cartati.switching.routing.exception;

import org.springframework.web.client.RestClientException;

/** The issuer did not answer within the refund call budget. */
public final class IssuerRefundTimeoutException extends RestClientException {

    public IssuerRefundTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
