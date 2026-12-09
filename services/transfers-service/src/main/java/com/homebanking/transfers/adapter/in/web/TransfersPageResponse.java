package com.homebanking.transfers.adapter.in.web;

import com.homebanking.transfers.application.port.in.TransfersPage;

import java.util.List;

/** A page of transfers, newest first. */
record TransfersPageResponse(List<TransferResponse> content, int page, int size, long totalElements, int totalPages) {

    static TransfersPageResponse from(TransfersPage page) {
        return new TransfersPageResponse(page.content().stream().map(TransferResponse::from).toList(), page.page(),
                page.size(), page.totalElements(), page.totalPages());
    }
}
