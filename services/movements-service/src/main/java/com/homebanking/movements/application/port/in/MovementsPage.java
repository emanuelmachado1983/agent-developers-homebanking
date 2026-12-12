package com.homebanking.movements.application.port.in;

import com.homebanking.movements.domain.MovementDetail;

import java.util.List;

/** One page of the statement, newest first. */
public record MovementsPage(List<MovementDetail> content, int page, int size, long totalElements, int totalPages) {

    public MovementsPage {
        content = List.copyOf(content);
    }
}
