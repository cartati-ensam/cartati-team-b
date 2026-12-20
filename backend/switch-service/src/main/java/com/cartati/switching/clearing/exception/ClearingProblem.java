package com.cartati.switching.clearing.exception;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Corps d'erreur = Problem de common.yaml : exactement ces champs (pas de "instance"). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ClearingProblem(String type, String title, int status, String detail, String code) {}
