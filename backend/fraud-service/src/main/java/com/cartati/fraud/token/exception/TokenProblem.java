package com.cartati.fraud.token.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

/** Corps d'erreur = Problem de common.yaml : exactement ces champs, rien d'autre (pas de "instance"). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TokenProblem(String type, String title, int status, String detail, String code, UUID transactionId) {}
