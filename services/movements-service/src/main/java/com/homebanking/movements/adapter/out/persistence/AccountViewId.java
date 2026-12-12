package com.homebanking.movements.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.UUID;

/** Natural key of an account view: (accountNumber, ownerId). */
@Embeddable
record AccountViewId(
        @Column(name = "account_number", nullable = false, length = 255) String accountNumber,
        @Column(name = "owner_id", nullable = false) UUID ownerId) implements Serializable {
}
