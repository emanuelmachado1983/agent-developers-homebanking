package com.homebanking.contracts;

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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Registry {@code messageType} header value ↔ record class (docs/EVENTS.md). Values follow {@code <Name>.v<version>}.
 */
public final class MessageTypes {

    public static final String USER_REGISTERED_V1 = "UserRegistered.v1";
    public static final String ACCOUNT_OPENED_V1 = "AccountOpened.v1";
    public static final String LEDGER_ENTRY_RECORDED_V1 = "LedgerEntryRecorded.v1";
    public static final String DEBIT_ACCOUNT_V1 = "DebitAccount.v1";
    public static final String CREDIT_ACCOUNT_V1 = "CreditAccount.v1";
    public static final String ACCOUNT_DEBITED_V1 = "AccountDebited.v1";
    public static final String ACCOUNT_DEBIT_REJECTED_V1 = "AccountDebitRejected.v1";
    public static final String ACCOUNT_CREDITED_V1 = "AccountCredited.v1";
    public static final String ACCOUNT_CREDIT_REJECTED_V1 = "AccountCreditRejected.v1";
    public static final String TRANSFER_COMPLETED_V1 = "TransferCompleted.v1";
    public static final String TRANSFER_FAILED_V1 = "TransferFailed.v1";

    private static final Map<String, Class<?>> CLASS_BY_TYPE;
    private static final Map<Class<?>, String> TYPE_BY_CLASS;

    static {
        Map<String, Class<?>> types = new LinkedHashMap<>();
        types.put(USER_REGISTERED_V1, UserRegistered.class);
        types.put(ACCOUNT_OPENED_V1, AccountOpened.class);
        types.put(LEDGER_ENTRY_RECORDED_V1, LedgerEntryRecorded.class);
        types.put(DEBIT_ACCOUNT_V1, DebitAccount.class);
        types.put(CREDIT_ACCOUNT_V1, CreditAccount.class);
        types.put(ACCOUNT_DEBITED_V1, AccountDebited.class);
        types.put(ACCOUNT_DEBIT_REJECTED_V1, AccountDebitRejected.class);
        types.put(ACCOUNT_CREDITED_V1, AccountCredited.class);
        types.put(ACCOUNT_CREDIT_REJECTED_V1, AccountCreditRejected.class);
        types.put(TRANSFER_COMPLETED_V1, TransferCompleted.class);
        types.put(TRANSFER_FAILED_V1, TransferFailed.class);
        CLASS_BY_TYPE = Map.copyOf(types);
        Map<Class<?>, String> reverse = new LinkedHashMap<>();
        types.forEach((type, clazz) -> reverse.put(clazz, type));
        TYPE_BY_CLASS = Map.copyOf(reverse);
    }

    private MessageTypes() {
    }

    /** @return the record class for a {@code messageType} header value, if known */
    public static Optional<Class<?>> classOf(String messageType) {
        return messageType == null ? Optional.empty() : Optional.ofNullable(CLASS_BY_TYPE.get(messageType));
    }

    /** @return the {@code messageType} header value for a record class, if known */
    public static Optional<String> typeOf(Class<?> recordClass) {
        return recordClass == null ? Optional.empty() : Optional.ofNullable(TYPE_BY_CLASS.get(recordClass));
    }

    /** @return every registered {@code messageType} → record class (immutable) */
    public static Map<String, Class<?>> all() {
        return CLASS_BY_TYPE;
    }
}
