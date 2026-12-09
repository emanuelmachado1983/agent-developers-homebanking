package com.homebanking.accounts.adapter.in.messaging;

import com.homebanking.contracts.Topics;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Set;

/**
 * D-003-04: the {@code replyTo} topics a command may name. A command whose {@code replyTo} is not in this list is an
 * invalid message ({@code accounts.commands-dlt}, no reply). Stage 1 default: only {@code transfers.replies}; later
 * stages extend it with {@code homebanking.accounts.commands.allowed-reply-topics}.
 *
 * @param allowedReplyTopics exact topic names (case sensitive); null or empty means the default
 */
@ConfigurationProperties("homebanking.accounts.commands")
public record ReplyTopicsProperties(List<String> allowedReplyTopics) {

    public ReplyTopicsProperties {
        allowedReplyTopics = allowedReplyTopics == null || allowedReplyTopics.isEmpty()
                ? List.of(Topics.TRANSFERS_REPLIES)
                : List.copyOf(allowedReplyTopics);
    }

    Set<String> allowed() {
        return Set.copyOf(allowedReplyTopics);
    }
}
