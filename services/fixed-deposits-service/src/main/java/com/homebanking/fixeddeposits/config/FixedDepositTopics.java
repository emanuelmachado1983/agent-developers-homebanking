package com.homebanking.fixeddeposits.config;

/**
 * Topic this service consumes and names as {@code replyTo} (docs/EVENTS.md). Declared here and not in
 * {@code libs/contracts}: SPEC-010 changes the contracts library by javadoc only.
 */
public final class FixedDepositTopics {

    /** Producer: accounts-service. Key: sagaId. */
    public static final String REPLIES = "fixed-deposits.replies";

    private FixedDepositTopics() {
    }
}
