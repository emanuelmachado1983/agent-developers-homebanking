package com.homebanking.cards.adapter.in.web;

import com.homebanking.cards.application.port.in.CardView;

import java.util.List;

/** The caller's card, or an empty list. */
record CardsListResponse(List<CardResponse> items) {

    static CardsListResponse from(List<CardView> views) {
        return new CardsListResponse(views.stream().map(CardResponse::from).toList());
    }
}
