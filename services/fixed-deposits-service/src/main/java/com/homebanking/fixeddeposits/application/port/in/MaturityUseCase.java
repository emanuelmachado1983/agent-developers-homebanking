package com.homebanking.fixeddeposits.application.port.in;

/** Pays the deposits that matured: {@code ACTIVE → MATURING} and the payout command. */
public interface MaturityUseCase {

    /**
     * One scan: the {@code ACTIVE} deposits with {@code maturesAt <= now}, ordered by {@code maturesAt}, at most the
     * configured batch size. Each one in its own transaction (lock, re-check under the lock). A failure on one deposit
     * is logged and does not stop the others.
     *
     * @return how many deposits started their payout
     */
    int payMaturedDeposits();
}
