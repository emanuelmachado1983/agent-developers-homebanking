package com.homebanking.payments.application.port.in;

/**
 * Reactions of the saga to the replies of accounts-service. Each one runs in one transaction. Duplicate or late
 * replies are ignored (INFO), never an error.
 *
 * @throws UnknownPaymentException (all methods) when the sagaId is not a known payment
 */
public interface PaymentReplyUseCase {

    void onDebited(PaymentReply reply);

    void onDebitRejected(PaymentReply reply);
}
