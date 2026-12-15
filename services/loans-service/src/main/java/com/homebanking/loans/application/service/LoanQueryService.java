package com.homebanking.loans.application.service;

import com.homebanking.loans.application.port.in.GetLoansQuery;
import com.homebanking.loans.application.port.in.LoansPage;
import com.homebanking.loans.application.port.out.LoanPort;
import com.homebanking.loans.domain.Loan;
import com.homebanking.loans.domain.LoanNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Visibility: the owner only. Another user's loan answers exactly like a missing one. */
@Service
public class LoanQueryService implements GetLoansQuery {

    private final LoanPort loanPort;

    public LoanQueryService(LoanPort loanPort) {
        this.loanPort = loanPort;
    }

    @Override
    @Transactional(readOnly = true)
    public Loan getLoan(UUID userId, UUID id) {
        return loanPort.findById(id).filter(l -> l.ownerId().equals(userId)).orElseThrow(LoanNotFoundException::new);
    }

    @Override
    @Transactional(readOnly = true)
    public LoansPage listLoans(UUID userId, int page, int size) {
        return loanPort.findByOwner(userId, page, size);
    }
}
