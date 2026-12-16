package com.cartati.switching.routing.exception;

import com.cartati.common.status.RefusalCode;

public class UnknownBinException extends RuntimeException {

    public UnknownBinException(String binPrefix) {
        super("No active issuer route for BIN " + binPrefix);
    }

    public RefusalCode getRefusalCode() {
        return RefusalCode.CARTE_INCONNUE;
    }
}
