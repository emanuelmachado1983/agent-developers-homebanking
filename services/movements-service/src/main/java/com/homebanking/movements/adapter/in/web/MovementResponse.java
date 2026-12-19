package com.homebanking.movements.adapter.in.web;

import com.homebanking.movements.domain.Money;
import com.homebanking.movements.domain.Movement;
import com.homebanking.movements.domain.MovementDetail;
import com.homebanking.movements.domain.TransferInfo;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One line of the statement. Amounts are strings with exactly 2 decimals. */
record MovementResponse(UUID entryId, String accountNumber, String accountType, String currency, String entryType,
                        String direction, String amount, String balanceAfter, String description,
                        Instant recordedAt, TransferRef transfer, UUID fixedDepositId,
                        UUID paymentId, UUID loanId, UUID cardPaymentId) {

    record TransferRef(UUID transferId, String counterpartyAccountNumber, String status) {

        static TransferRef from(TransferInfo info) {
            return info == null ? null
                    : new TransferRef(info.transferId(), info.counterpartyAccountNumber(), info.status().name());
        }
    }

    static MovementResponse from(MovementDetail detail) {
        Movement m = detail.movement();
        return new MovementResponse(m.entryId(), m.accountNumber(), detail.accountType(),
                m.amount().currency().name(), m.entryType().name(), m.direction().name(), plain(m.amount().amount()),
                plain(m.balanceAfter().amount()), m.description(), m.recordedAt(), TransferRef.from(detail.transfer()),
                m.fixedDepositId(), m.paymentId(), m.loanId(), m.cardPaymentId());
    }

    static String plain(BigDecimal amount) {
        return amount.setScale(Money.SCALE, Money.ROUNDING).toPlainString();
    }
}
