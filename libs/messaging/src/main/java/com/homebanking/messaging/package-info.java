/**
 * Shared messaging infrastructure (ARCHITECTURE.md, "Messaging reliability"): transactional outbox, idempotent
 * consumers, Kafka error-handling defaults and correlation id propagation. Services only add the dependency;
 * everything is wired by {@link com.homebanking.messaging.autoconfigure.MessagingAutoConfiguration}.
 */
package com.homebanking.messaging;
