/**
 * Clearing module of switch-service (owner: P4 Safia), was clearing-service until ADR-0004.
 *
 * <p>End of day: reads the day's captures and refunds from the switch journal (through the routing module's
 * service package), writes the clearing file and publishes clearing.file.ready through its outbox.
 * Tables: clearing_batches, clearing_items, outbox_events (migration V100 and up, in db/migration/clearing).
 *
 * <p>Other modules may call its {@code service} package only, never its repositories, entities or
 * controllers (checked by ModuleBoundariesTest).
 */
package com.cartati.switching.clearing;
