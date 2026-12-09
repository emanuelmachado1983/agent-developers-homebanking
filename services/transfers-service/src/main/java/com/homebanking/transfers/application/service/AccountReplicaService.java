package com.homebanking.transfers.application.service;

import com.homebanking.transfers.application.port.in.RegisterAccountUseCase;
import com.homebanking.transfers.application.port.out.AccountReplicaPort;
import com.homebanking.transfers.application.port.out.ProcessedMessagePort;
import com.homebanking.transfers.domain.AccountReplica;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountReplicaService implements RegisterAccountUseCase {

    private static final Logger log = LoggerFactory.getLogger(AccountReplicaService.class);

    private final ProcessedMessagePort processedMessagePort;
    private final AccountReplicaPort replicaPort;

    public AccountReplicaService(ProcessedMessagePort processedMessagePort, AccountReplicaPort replicaPort) {
        this.processedMessagePort = processedMessagePort;
        this.replicaPort = replicaPort;
    }

    @Override
    @Transactional
    public void register(String messageId, AccountReplica account) {
        if (!processedMessagePort.markProcessed(messageId)) {
            log.info("AccountOpened already processed (same messageId), skipped");
            return;
        }
        // A different message about the same account (redelivery with another id) just overwrites the same row.
        replicaPort.upsert(account);
    }
}
