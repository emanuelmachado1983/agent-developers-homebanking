package com.homebanking.transfers.application.port.in;

import com.homebanking.transfers.domain.Transfer;

import java.util.List;

/** One page of transfers, newest first. */
public record TransfersPage(List<Transfer> content, int page, int size, long totalElements, int totalPages) {

    public TransfersPage {
        content = List.copyOf(content);
    }
}
