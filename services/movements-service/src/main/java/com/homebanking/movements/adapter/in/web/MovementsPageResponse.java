package com.homebanking.movements.adapter.in.web;

import com.homebanking.movements.application.port.in.MovementsPage;

import java.util.List;

/** A page of the statement, newest first (docs/CONVENTIONS.md). */
record MovementsPageResponse(List<MovementResponse> content, int page, int size, long totalElements,
                             int totalPages) {

    static MovementsPageResponse from(MovementsPage page) {
        return new MovementsPageResponse(page.content().stream().map(MovementResponse::from).toList(), page.page(),
                page.size(), page.totalElements(), page.totalPages());
    }
}
