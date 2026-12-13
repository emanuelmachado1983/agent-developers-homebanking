package com.homebanking.fixeddeposits.application.service;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** ERROR alerts of REQUIRES_ATTENTION, logged only once the new state is durable (a rollback must not alert). */
final class DepositAlerts {

    private DepositAlerts() {
    }

    static void afterCommit(Runnable alert) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    alert.run();
                }
            });
        } else {
            alert.run();
        }
    }
}
