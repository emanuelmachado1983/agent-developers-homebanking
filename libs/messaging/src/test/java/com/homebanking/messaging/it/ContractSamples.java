package com.homebanking.messaging.it;

import com.homebanking.contracts.v1.AccountCreditRejected;
import com.homebanking.contracts.v1.AccountCredited;
import com.homebanking.contracts.v1.AccountDebitRejected;
import com.homebanking.contracts.v1.AccountDebited;
import com.homebanking.contracts.v1.AccountOpened;
import com.homebanking.contracts.v1.CreditAccount;
import com.homebanking.contracts.v1.DebitAccount;
import com.homebanking.contracts.v1.LedgerEntryRecorded;
import com.homebanking.contracts.v1.TransferCompleted;
import com.homebanking.contracts.v1.TransferFailed;
import com.homebanking.contracts.v1.UserRegistered;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One sample per message of docs/EVENTS.md. Amounts are built without scale 2 on purpose ("100", "1500.5"). */
public final class ContractSamples {

    public static final Instant AT = Instant.parse("2026-12-07T10:15:30.123456Z");

    private ContractSamples() {
    }

    public static List<Object> all() {
        UUID op = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID saga = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID user = UUID.fromString("33333333-3333-3333-3333-333333333333");
        return List.of(
                new UserRegistered(user, "ana@example.com", "Ana Perez", AT),
                new AccountOpened("0000000001", user, "SAVINGS", "ARS", AT),
                new LedgerEntryRecorded(UUID.fromString("44444444-4444-4444-4444-444444444444"), "0000000001", user,
                        "TRANSFER_OUT", new BigDecimal("100"), "ARS", new BigDecimal("1500.5"), "Rent",
                        saga.toString(), AT),
                new LedgerEntryRecorded(UUID.fromString("55555555-5555-5555-5555-555555555555"), "0000000001", user,
                        "DEPOSIT", new BigDecimal("100.00"), "USD", new BigDecimal("100.00"), "Cash", null, AT),
                new DebitAccount(op, saga, "0000000001", user, new BigDecimal("100"), "ARS", "TRANSFER_OUT", "Rent"),
                new DebitAccount(op, saga, "0000000001", null, new BigDecimal("0.01"), "ARS", "TRANSFER_OUT", "No owner check"),
                new CreditAccount(op, saga, "0000000002", new BigDecimal("1000000.00"), "ARS", "TRANSFER_IN", "Rent"),
                new AccountDebited(op, saga, "0000000001", new BigDecimal("100"), new BigDecimal("0")),
                new AccountDebitRejected(op, saga, "0000000001", "INSUFFICIENT_FUNDS"),
                new AccountCredited(op, saga, "0000000002", new BigDecimal("100.5"), new BigDecimal("200.10")),
                new AccountCreditRejected(op, saga, "0000000002", "ACCOUNT_NOT_FOUND"),
                new TransferCompleted(saga, "0000000001", "0000000002", new BigDecimal("100"), "ARS", AT),
                new TransferFailed(saga, "0000000001", "0000000002", new BigDecimal("100"), "ARS",
                        "CURRENCY_MISMATCH", true, AT),
                new TransferFailed(saga, "0000000001", "0000000002", new BigDecimal("7.5"), "USD",
                        "INSUFFICIENT_FUNDS", false, AT));
    }
}
