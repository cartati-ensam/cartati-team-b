package com.cartati.switching.routing.exception;

import java.util.UUID;

public record ProblemBody(String type, String title, int status, String detail, String code,
                          UUID transactionId) {
}
