package com.homebanking.loans.config;

/**
 * Topic this service consumes and names as {@code replyTo} (docs/EVENTS.md). Declared here and not in
 * {@code libs/contracts}: SPEC-014 changes that library by javadoc only.
 */
public final class LoanTopics {

    /** Producer: accounts-service. Key: sagaId. */
    public static final String REPLIES = "loans.replies";

    private LoanTopics() {
    }
}
