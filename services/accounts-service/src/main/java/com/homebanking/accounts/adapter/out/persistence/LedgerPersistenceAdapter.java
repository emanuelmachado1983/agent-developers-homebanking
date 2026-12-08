package com.homebanking.accounts.adapter.out.persistence;

import com.homebanking.accounts.application.port.out.LedgerPort;
import com.homebanking.accounts.domain.Currency;
import com.homebanking.accounts.domain.LedgerEntry;
import com.homebanking.accounts.domain.Money;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
class LedgerPersistenceAdapter implements LedgerPort {

    private final SpringDataLedgerEntryRepository entries;
    private final SpringDataAccountRepository accounts;

    LedgerPersistenceAdapter(SpringDataLedgerEntryRepository entries, SpringDataAccountRepository accounts) {
        this.entries = entries;
        this.accounts = accounts;
    }

    @Override
    public void record(LedgerEntry entry) {
        entries.save(new LedgerEntryJpaEntity(entry.id(), entry.accountNumber(), entry.entryType(),
                entry.amount().amount(), entry.balanceAfter().amount(), entry.description(), entry.reference(),
                entry.recordedAt()));
    }

    @Override
    public List<LedgerEntry> findNewestFirst(String accountNumber, int page, int size) {
        Currency currency = accounts.findByAccountNumber(accountNumber)
                .map(AccountJpaEntity::getCurrency)
                .orElse(null);
        if (currency == null) {
            return List.of();
        }
        return entries.findByAccountNumberOrderBySeqDesc(accountNumber, PageRequest.of(page, size)).stream()
                .map(e -> toDomain(e, currency))
                .toList();
    }

    @Override
    public long count(String accountNumber) {
        return entries.countByAccountNumber(accountNumber);
    }

    private static LedgerEntry toDomain(LedgerEntryJpaEntity e, Currency currency) {
        return new LedgerEntry(e.getEntryId(), e.getAccountNumber(), e.getEntryType(), Money.of(e.getAmount(), currency),
                Money.of(e.getBalanceAfter(), currency), e.getDescription(), e.getReference(), e.getRecordedAt());
    }
}
