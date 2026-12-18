package com.cartati.fraud.detection.exception;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Corps d'erreur = Problem de contracts/common/common.yaml : exactement ces champs, rien d'autre. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProblemBody(String type, String title, int status, String detail, String code) {}
