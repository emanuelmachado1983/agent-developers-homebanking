package com.homebanking.accounts.application.port.in;

/**
 * {@code DebitAccount.v1}: applies the debit or rejects it, and sends the reply ({@code AccountDebited.v1} /
 * {@code AccountDebitRejected.v1}) through the outbox, all in one transaction. A message already processed
 * (same messageId) does nothing; an operationId already applied resends the stored reply and changes nothing.
 * Business rejections are replies, never exceptions.
 */
public interface DebitAccountUseCase {

    void debit(MoneyCommand command);
}
