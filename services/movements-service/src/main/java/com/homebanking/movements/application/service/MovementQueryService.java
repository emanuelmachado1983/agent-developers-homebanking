package com.homebanking.movements.application.service;

import com.homebanking.movements.application.port.in.GetMovementsQuery;
import com.homebanking.movements.application.port.in.MovementsPage;
import com.homebanking.movements.application.port.out.AccountViewPort;
import com.homebanking.movements.application.port.out.MovementPort;
import com.homebanking.movements.application.port.out.TransferOutcomePort;
import com.homebanking.movements.domain.AccountNotFoundException;
import com.homebanking.movements.domain.AccountView;
import com.homebanking.movements.domain.Currency;
import com.homebanking.movements.domain.CurrencyTotals;
import com.homebanking.movements.domain.Direction;
import com.homebanking.movements.domain.Movement;
import com.homebanking.movements.domain.MovementCriteria;
import com.homebanking.movements.domain.MovementDetail;
import com.homebanking.movements.domain.TransferInfo;
import com.homebanking.movements.domain.TransferOutcome;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Reads the statement: filters and pages in the database, then joins the page with accounts and outcomes. */
@Service
public class MovementQueryService implements GetMovementsQuery {

    private final MovementPort movementPort;
    private final AccountViewPort accountViewPort;
    private final TransferOutcomePort transferOutcomePort;

    public MovementQueryService(MovementPort movementPort, AccountViewPort accountViewPort,
                                TransferOutcomePort transferOutcomePort) {
        this.movementPort = movementPort;
        this.accountViewPort = accountViewPort;
        this.transferOutcomePort = transferOutcomePort;
    }

    @Override
    @Transactional(readOnly = true)
    public MovementsPage list(MovementCriteria criteria, int page, int size) {
        requireOwnAccount(criteria);
        MovementPort.Slice slice = movementPort.find(criteria, page, size);

        Set<String> accountNumbers = new LinkedHashSet<>();
        Set<UUID> transferIds = new LinkedHashSet<>();
        for (Movement movement : slice.content()) {
            accountNumbers.add(movement.accountNumber());
            if (movement.entryType().isTransfer()) {
                transferIds.add(movement.transferId());
            }
        }
        Map<String, String> accountTypes = new HashMap<>();
        if (!accountNumbers.isEmpty()) {
            for (AccountView account : accountViewPort.find(criteria.ownerId(), accountNumbers)) {
                accountTypes.put(account.accountNumber(), account.type());
            }
        }
        Map<UUID, TransferOutcome> outcomes = new HashMap<>();
        if (!transferIds.isEmpty()) {
            for (TransferOutcome outcome : transferOutcomePort.findAllById(transferIds)) {
                outcomes.put(outcome.transferId(), outcome);
            }
        }
        List<MovementDetail> content = slice.content().stream()
                .map(m -> new MovementDetail(m, accountTypes.get(m.accountNumber()),
                        TransferInfo.of(m, m.entryType().isTransfer() ? outcomes.get(m.transferId()) : null)))
                .toList();
        int totalPages = (int) ((slice.totalElements() + size - 1) / size);
        return new MovementsPage(content, page, size, slice.totalElements(), totalPages);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CurrencyTotals> summary(MovementCriteria criteria) {
        requireOwnAccount(criteria);
        Map<Currency, BigDecimal[]> sums = new EnumMap<>(Currency.class);
        Map<Currency, Long> counts = new EnumMap<>(Currency.class);
        for (MovementPort.TypeTotal total : movementPort.totals(criteria)) {
            BigDecimal[] pair = sums.computeIfAbsent(total.currency(),
                    c -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            int index = total.entryType().direction() == Direction.CREDIT ? 0 : 1;
            pair[index] = pair[index].add(total.sum());
            counts.merge(total.currency(), total.count(), Long::sum);
        }
        // EnumMap iterates in enum order: ARS, USD
        return sums.entrySet().stream()
                .map(e -> new CurrencyTotals(e.getKey(), e.getValue()[0], e.getValue()[1], counts.get(e.getKey())))
                .toList();
    }

    /** Missing and not-owned accounts look the same. */
    private void requireOwnAccount(MovementCriteria criteria) {
        String account = criteria.accountNumber();
        if (account == null) {
            return;
        }
        boolean known = accountViewPort.exists(account, criteria.ownerId())
                || movementPort.existsForOwner(account, criteria.ownerId());
        if (!known) {
            throw new AccountNotFoundException();
        }
    }
}
