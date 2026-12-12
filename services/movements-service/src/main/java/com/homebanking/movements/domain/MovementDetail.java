package com.homebanking.movements.domain;

/** A movement joined (at query time) with the type of its account and its transfer. Both may be {@code null}. */
public record MovementDetail(Movement movement, String accountType, TransferInfo transfer) {
}
