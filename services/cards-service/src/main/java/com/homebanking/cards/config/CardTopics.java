package com.homebanking.cards.config;

/** Topic this service consumes and names as {@code replyTo} (docs/EVENTS.md). */
public final class CardTopics {

    /** Producer: accounts-service. Key: sagaId. */
    public static final String REPLIES = "cards.replies";

    private CardTopics() {
    }
}
