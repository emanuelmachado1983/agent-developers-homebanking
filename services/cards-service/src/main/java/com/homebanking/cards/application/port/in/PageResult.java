package com.homebanking.cards.application.port.in;

import java.util.List;

/** One page of a list, newest first. */
public record PageResult<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public PageResult {
        content = List.copyOf(content);
    }
}
