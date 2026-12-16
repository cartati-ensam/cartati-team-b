/**
 * Detection module of fraud-service (owner: P4 Safia), the fraud rules (was fraud-service before ADR-0004).
 *
 * <p>POST /api/fraud/evaluate and the rules API: frequency, amount and country rules, ALLOW or DENY with a reason.
 * Tables: fraud_rules, fraud_events, card_profiles (migrations V1 to V99, in db/migration/detection).
 *
 * <p>Other modules may call its {@code service} package only, never its repositories, entities or
 * controllers (checked by ModuleBoundariesTest).
 */
package com.cartati.fraud.detection;
