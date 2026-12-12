package com.homebanking.movements.application.port.in;

import com.homebanking.movements.domain.AccountView;
import com.homebanking.movements.domain.Movement;
import com.homebanking.movements.domain.TransferOutcome;

/**
 * Builds the read model from consumed events. Every method is idempotent twice: by {@code messageId} and by the
 * natural key of what it stores, so a replay (D-006-04) changes nothing.
 */
public interface ProjectionUseCase {

    void accountOpened(String messageId, AccountView account);

    void ledgerEntryRecorded(String messageId, Movement movement);

    /** A contradicting outcome of the same transfer is logged and ignored: the first one wins. */
    void transferFinished(String messageId, TransferOutcome outcome);
}
