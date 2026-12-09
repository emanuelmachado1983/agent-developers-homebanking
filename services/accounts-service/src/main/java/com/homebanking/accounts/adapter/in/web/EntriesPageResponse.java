package com.homebanking.accounts.adapter.in.web;

import com.homebanking.accounts.application.port.in.EntriesPage;

import java.util.List;

/** A page of entries, newest first. */
record EntriesPageResponse(List<EntryResponse> content, int page, int size, long totalElements, int totalPages) {

    static EntriesPageResponse from(EntriesPage page) {
        return new EntriesPageResponse(page.content().stream().map(EntryResponse::from).toList(), page.page(),
                page.size(), page.totalElements(), page.totalPages());
    }
}
