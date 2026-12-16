/**
 * Token module of fraud-service (owner: P4 Safia), was token-service until ADR-0004 (bonus: mobile wallet).
 *
 * <p>Wallet tokens, one-time cryptograms, anti-replay. The vault of real card numbers: encrypted with its own key,
 * never read by the detection module. Tables: tokens, cryptograms, token_usage_log (migration V100 and up,
 * in db/migration/token).
 *
 * <p>Other modules may call its {@code service} package only, never its repositories, entities or
 * controllers (checked by ModuleBoundariesTest).
 */
package com.cartati.fraud.token;
