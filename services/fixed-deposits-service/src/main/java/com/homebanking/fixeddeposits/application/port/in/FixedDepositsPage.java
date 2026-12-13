package com.homebanking.fixeddeposits.application.port.in;

import com.homebanking.fixeddeposits.domain.FixedDeposit;

import java.util.List;

/** One page of fixed deposits, newest first. */
public record FixedDepositsPage(List<FixedDeposit> content, int page, int size, long totalElements, int totalPages) {

    public FixedDepositsPage {
        content = List.copyOf(content);
    }
}
