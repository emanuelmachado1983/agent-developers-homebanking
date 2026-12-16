package com.homebanking.cards.adapter.out.persistence;

import com.homebanking.cards.domain.InstallmentRow;
import com.homebanking.cards.domain.MerchantCategory;
import com.homebanking.cards.domain.Money;
import com.homebanking.cards.domain.Purchase;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * A purchase with its installments. {@code fully_billed} lets the closing job find the purchases that still have
 * installments to bill through an index.
 */
@Entity
@Table(name = "purchase", indexes = {
        @Index(name = "idx_purchase_card_created", columnList = "card_id, created_at"),
        @Index(name = "idx_purchase_card_billed", columnList = "card_id, fully_billed")})
class PurchaseJpaEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "card_id", nullable = false)
    private UUID cardId;

    @Column(name = "merchant_id", nullable = false, length = 40)
    private String merchantId;

    @Column(name = "merchant_name", nullable = false, length = 60)
    private String merchantName;

    @Enumerated(EnumType.STRING)
    @Column(name = "merchant_category", nullable = false, length = 20)
    private MerchantCategory merchantCategory;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "installments", nullable = false)
    private int installments;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "fully_billed", nullable = false)
    private boolean fullyBilled;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "purchase_installment", joinColumns = @JoinColumn(name = "purchase_id"))
    @MapKeyColumn(name = "number")
    private Map<Integer, InstallmentEmbeddable> rows = new TreeMap<>();

    protected PurchaseJpaEntity() {
    }

    static PurchaseJpaEntity from(Purchase purchase) {
        PurchaseJpaEntity entity = new PurchaseJpaEntity();
        entity.id = purchase.id();
        entity.cardId = purchase.cardId();
        entity.merchantId = purchase.merchantId();
        entity.merchantName = purchase.merchantName();
        entity.merchantCategory = purchase.merchantCategory();
        entity.amount = purchase.amount().amount();
        entity.installments = purchase.installments();
        entity.createdAt = purchase.createdAt();
        entity.apply(purchase);
        return entity;
    }

    /** Copies the mutable part: which installments are billed, and in which statement. */
    void apply(Purchase purchase) {
        this.fullyBilled = purchase.fullyBilled();
        for (InstallmentRow row : purchase.rows()) {
            this.rows.put(row.number(), InstallmentEmbeddable.from(row));
        }
    }

    Purchase toDomain() {
        List<InstallmentRow> list = new ArrayList<>();
        rows.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> list.add(e.getValue().toDomain(e.getKey())));
        return Purchase.restore(id, cardId, merchantId, merchantName, merchantCategory, Money.ars(amount),
                installments, createdAt, list);
    }
}
