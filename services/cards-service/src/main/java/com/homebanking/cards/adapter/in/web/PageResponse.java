package com.homebanking.cards.adapter.in.web;

import com.homebanking.cards.application.port.in.PageResult;

import java.util.List;
import java.util.function.Function;

/** Page shape of docs/CONVENTIONS.md. */
record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    static <S, T> PageResponse<T> from(PageResult<S> page, Function<S, T> mapper) {
        return new PageResponse<>(page.content().stream().map(mapper).toList(), page.page(), page.size(),
                page.totalElements(), page.totalPages());
    }
}
