/**
 * Kafka test helpers on an embedded broker (H-8): read what services publish ({@link
 * com.homebanking.testing.kafka.KafkaTestConsumer}, including draining topics to their end offsets), send raw records
 * with arbitrary headers ({@link com.homebanking.testing.kafka.KafkaTestProducer}) and assert that a record reached
 * {@code <topic>-dlt} without retries ({@link com.homebanking.testing.kafka.DeadLetterAssertions}).
 */
package com.homebanking.testing.kafka;
