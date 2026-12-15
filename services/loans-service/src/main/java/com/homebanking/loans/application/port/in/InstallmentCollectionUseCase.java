package com.homebanking.loans.application.port.in;

/** Starts the collection of the installments that are due (or overdue and ready for a new attempt). */
public interface InstallmentCollectionUseCase {

    /**
     * One scan: the {@code ACTIVE} loans whose oldest unpaid installment is {@code SCHEDULED} with
     * {@code dueAt <= now} or {@code OVERDUE} with {@code nextAttemptAt <= now}, oldest first, at most the configured
     * batch size. Each loan in its own transaction (lock, re-check under the lock). A failure on one loan is logged and
     * does not stop the others. Loans that fell due while the service was paused are collected on the next runs, one
     * installment at a time per loan.
     *
     * @return how many collection attempts were started
     */
    int collectDueInstallments();
}
