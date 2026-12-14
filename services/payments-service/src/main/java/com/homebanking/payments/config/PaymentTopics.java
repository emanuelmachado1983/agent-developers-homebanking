package com.homebanking.payments.config;

/** Topic this service consumes and names as {@code replyTo} (docs/EVENTS.md). */
public final class PaymentTopics {

    /** Producer: accounts-service. Key: sagaId. */
    public static final String REPLIES = "payments.replies";

    private PaymentTopics() {
    }
}
