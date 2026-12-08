package com.homebanking.accounts.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * The result of a debit/credit command, stored by {@code operationId} so that the same money movement sent again
 * (even in a new message) changes nothing and gets exactly the same reply.
 *
 * @param amount       the applied amount (applied outcomes only, null for rejections)
 * @param balanceAfter the balance right after the movement (applied outcomes only, null for rejections)
 * @param reason       why it was rejected (rejections only, null when applied)
 */
public record OperationOutcome(UUID operationId, UUID sagaId, String accountNumber, Kind kind, Money amount,
                               Money balanceAfter, RejectionReason reason) {

    public enum Kind {
        DEBITED(Direction.DEBIT),
        DEBIT_REJECTED(Direction.DEBIT),
        CREDITED(Direction.CREDIT),
        CREDIT_REJECTED(Direction.CREDIT);

        private final Direction direction;

        Kind(Direction direction) {
            this.direction = direction;
        }

        public Direction direction() {
            return direction;
        }

        public boolean isRejection() {
            return this == DEBIT_REJECTED || this == CREDIT_REJECTED;
        }
    }

    public enum Direction {
        DEBIT,
        CREDIT
    }

    public OperationOutcome {
        Objects.requireNonNull(operationId, "operationId must not be null");
        Objects.requireNonNull(sagaId, "sagaId must not be null");
        Objects.requireNonNull(accountNumber, "accountNumber must not be null");
        Objects.requireNonNull(kind, "kind must not be null");
        if (kind.isRejection()) {
            Objects.requireNonNull(reason, "reason must not be null for a rejection");
        } else {
            Objects.requireNonNull(amount, "amount must not be null when applied");
            Objects.requireNonNull(balanceAfter, "balanceAfter must not be null when applied");
        }
    }

    public static OperationOutcome applied(UUID operationId, UUID sagaId, Direction direction, LedgerEntry entry) {
        return new OperationOutcome(operationId, sagaId, entry.accountNumber(),
                direction == Direction.DEBIT ? Kind.DEBITED : Kind.CREDITED, entry.amount(), entry.balanceAfter(),
                null);
    }

    public static OperationOutcome rejected(UUID operationId, UUID sagaId, String accountNumber, Direction direction,
                                            RejectionReason reason) {
        return new OperationOutcome(operationId, sagaId, accountNumber,
                direction == Direction.DEBIT ? Kind.DEBIT_REJECTED : Kind.CREDIT_REJECTED, null, null, reason);
    }
}
