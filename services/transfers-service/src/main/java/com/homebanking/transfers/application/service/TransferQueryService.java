package com.homebanking.transfers.application.service;

import com.homebanking.transfers.application.port.in.GetTransfersQuery;
import com.homebanking.transfers.application.port.in.TransfersPage;
import com.homebanking.transfers.application.port.out.AccountReplicaPort;
import com.homebanking.transfers.application.port.out.TransferPort;
import com.homebanking.transfers.domain.AccountReplica;
import com.homebanking.transfers.domain.Transfer;
import com.homebanking.transfers.domain.TransferNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Visibility: the user owns the source or the destination account (by the replica). Otherwise it does not exist. */
@Service
public class TransferQueryService implements GetTransfersQuery {

    private final TransferPort transferPort;
    private final AccountReplicaPort replicaPort;

    public TransferQueryService(TransferPort transferPort, AccountReplicaPort replicaPort) {
        this.transferPort = transferPort;
        this.replicaPort = replicaPort;
    }

    @Override
    @Transactional(readOnly = true)
    public Transfer getTransfer(UUID userId, UUID transferId) {
        Transfer transfer = transferPort.findById(transferId).orElseThrow(TransferNotFoundException::new);
        if (!ownsAccount(userId, transfer.sourceAccountNumber())
                && !ownsAccount(userId, transfer.destinationAccountNumber())) {
            throw new TransferNotFoundException();
        }
        return forCaller(userId, transfer);
    }

    @Override
    @Transactional(readOnly = true)
    public TransfersPage listTransfers(UUID userId, int page, int size) {
        List<String> accountNumbers = replicaPort.findByOwnerId(userId).stream()
                .map(AccountReplica::accountNumber).toList();
        if (accountNumbers.isEmpty()) {
            return new TransfersPage(List.of(), page, size, 0, 0);
        }
        TransfersPage result = transferPort.findByAccounts(accountNumbers, page, size);
        return new TransfersPage(result.content().stream().map(t -> forCaller(userId, t)).toList(), result.page(),
                result.size(), result.totalElements(), result.totalPages());
    }

    /** D-004-10: only the owner of the source account sees why a transfer failed; the receiver sees the status. */
    private Transfer forCaller(UUID userId, Transfer transfer) {
        return ownsAccount(userId, transfer.sourceAccountNumber()) ? transfer : transfer.withoutFailureReasons();
    }

    private boolean ownsAccount(UUID userId, String accountNumber) {
        return replicaPort.findByAccountNumber(accountNumber).filter(a -> a.isOwnedBy(userId)).isPresent();
    }
}
