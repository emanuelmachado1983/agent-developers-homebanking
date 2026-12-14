package com.homebanking.accounts.adapter.in.messaging;

import com.homebanking.contracts.Topics;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Set;

/**
 * D-003-04: the {@code replyTo} topics a command may name. A command whose {@code replyTo} is not in this list is an
 * invalid message ({@code accounts.commands-dlt}, no reply). Default: {@code transfers.replies}, {@code fixed-deposits.replies} (SPEC-010) and {@code payments.replies} (SPEC-012); later
 * stages extend it with {@code homebanking.accounts.commands.allowed-reply-topics}.
 *
 * @param allowedReplyTopics exact topic names (case sensitive); null or empty means the default
 */
@ConfigurationProperties("homebanking.accounts.commands")
public record ReplyTopicsProperties(List<String> allowedReplyTopics) {

    /** Reply topic of fixed-deposits-service (docs/EVENTS.md, SPEC-010). */
    public static final String FIXED_DEPOSITS_REPLIES = "fixed-deposits.replies";

    /** Reply topic of payments-service (docs/EVENTS.md, SPEC-012). */
    public static final String PAYMENTS_REPLIES = "payments.replies";

    public ReplyTopicsProperties {
        allowedReplyTopics = allowedReplyTopics == null || allowedReplyTopics.isEmpty()
                ? List.of(Topics.TRANSFERS_REPLIES, FIXED_DEPOSITS_REPLIES, PAYMENTS_REPLIES)
                : List.copyOf(allowedReplyTopics);
    }

    Set<String> allowed() {
        return Set.copyOf(allowedReplyTopics);
    }
}
