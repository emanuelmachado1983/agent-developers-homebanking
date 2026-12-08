package com.homebanking.contracts;

/**
 * Topic names (docs/EVENTS.md, "Topics (stage 1)").
 */
public final class Topics {

    /** Producer: users-service. Key: userId. */
    public static final String USERS_EVENTS = "users.events";
    /** Producer: accounts-service. Key: accountNumber. */
    public static final String ACCOUNTS_EVENTS = "accounts.events";
    /** Producer: transfers-service (and later other orchestrators). Key: accountNumber. */
    public static final String ACCOUNTS_COMMANDS = "accounts.commands";
    /** Producer: accounts-service (replies to transfers). Key: sagaId. */
    public static final String TRANSFERS_REPLIES = "transfers.replies";
    /** Producer: transfers-service. Key: transferId. */
    public static final String TRANSFERS_EVENTS = "transfers.events";

    private Topics() {
    }
}
