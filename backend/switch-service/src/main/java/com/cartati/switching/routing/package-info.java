/**
 * Routing module of switch-service (owner: P3 Azar), the switch core (was switch-service before ADR-0004).
 *
 * <p>BIN routing, transaction journal, timeout and automatic reversal, refunds routed to the issuer, fault mode.
 * Tables: issuers, bin_routes, switch_transactions, switch_messages, reversals, switch_refunds, fault_rules
 * (migrations V1 to V99, in db/migration/routing).
 *
 * <p>Other modules may call its {@code service} package only, never its repositories, entities or
 * controllers (checked by ModuleBoundariesTest).
 */
package com.cartati.switching.routing;
