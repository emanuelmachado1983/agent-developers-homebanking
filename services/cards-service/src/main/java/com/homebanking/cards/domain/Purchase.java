package com.homebanking.cards.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A simulated purchase (D-016-02) in 1, 3, 6 or 12 interest-free installments. The merchant is copied from the catalog.
 * Installment 1 is billed in the statement that closes next after the purchase, installment k in the (k-1)-th
 * statement after it: {@link #billNext} always bills the lowest unbilled installment, so one is never billed twice.
 */
public final class Purchase {

    /** For n > 1 installments the amount must be at least n x this (coordinator decision on SPEC-016). */
    static final BigDecimal MINIMUM_PER_INSTALLMENT = new BigDecimal("1.00");

    private final UUID id;
    private final UUID cardId;
    private final String merchantId;
    private final String merchantName;
    private final MerchantCategory merchantCategory;
    private final Money amount;
    private final int installments;
    private final Instant createdAt;
    private final List<InstallmentRow> rows;

    private Purchase(UUID id, UUID cardId, String merchantId, String merchantName, MerchantCategory merchantCategory,
                     Money amount, int installments, Instant createdAt, List<InstallmentRow> rows) {
        this.id = Objects.requireNonNull(id);
        this.cardId = Objects.requireNonNull(cardId);
        this.merchantId = Objects.requireNonNull(merchantId);
        this.merchantName = Objects.requireNonNull(merchantName);
        this.merchantCategory = Objects.requireNonNull(merchantCategory);
        this.amount = Objects.requireNonNull(amount);
        this.installments = installments;
        this.createdAt = Objects.requireNonNull(createdAt);
        this.rows = new ArrayList<>(rows);
    }

    /**
     * @throws InstallmentsNotOfferedException      the policy does not offer that number of installments
     * @throws AmountTooLowForInstallmentsException n > 1 and the amount is below n x 1.00 (so every installment is
     *                                              about 1.00 or more and never negative)
     */
    public static Purchase create(UUID id, UUID cardId, Merchant merchant, Money amount, int installments,
                                  Instant now, CardPolicy policy) {
        if (!policy.offersInstallments(installments)) {
            throw new InstallmentsNotOfferedException();
        }
        if (installments > 1 && amount.amount().compareTo(
                MINIMUM_PER_INSTALLMENT.multiply(BigDecimal.valueOf(installments))) < 0) {
            throw new AmountTooLowForInstallmentsException();
        }
        List<Money> parts = policy.split(amount, installments);
        List<InstallmentRow> rows = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            rows.add(new InstallmentRow(i + 1, parts.get(i), null));
        }
        return new Purchase(id, cardId, merchant.id(), merchant.name(), merchant.category(), amount, installments,
                now, rows);
    }

    /** Rebuilds a stored purchase (persistence adapter). */
    public static Purchase restore(UUID id, UUID cardId, String merchantId, String merchantName,
                                   MerchantCategory merchantCategory, Money amount, int installments,
                                   Instant createdAt, List<InstallmentRow> rows) {
        return new Purchase(id, cardId, merchantId, merchantName, merchantCategory, amount, installments, createdAt,
                rows);
    }

    public Optional<InstallmentRow> nextUnbilled() {
        return rows.stream().filter(r -> !r.isBilled()).findFirst();
    }

    public boolean fullyBilled() {
        return nextUnbilled().isEmpty();
    }

    public int billedInstallments() {
        return (int) rows.stream().filter(InstallmentRow::isBilled).count();
    }

    /** Sum of the installments not billed yet. */
    public Money unbilledAmount() {
        Money sum = Money.zero(Currency.ARS);
        for (InstallmentRow row : rows) {
            if (!row.isBilled()) {
                sum = sum.plus(row.amount());
            }
        }
        return sum;
    }

    /**
     * Bills the lowest unbilled installment in the statement.
     *
     * @return the installment billed
     * @throws IllegalStateException everything was billed already
     */
    public InstallmentRow billNext(int statementNumber) {
        InstallmentRow next = nextUnbilled().orElseThrow(() -> new IllegalStateException("already fully billed"));
        InstallmentRow billed = new InstallmentRow(next.number(), next.amount(), statementNumber);
        rows.set(next.number() - 1, billed);
        return billed;
    }

    public UUID id() {
        return id;
    }

    public UUID cardId() {
        return cardId;
    }

    public String merchantId() {
        return merchantId;
    }

    public String merchantName() {
        return merchantName;
    }

    public MerchantCategory merchantCategory() {
        return merchantCategory;
    }

    public Money amount() {
        return amount;
    }

    public int installments() {
        return installments;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public List<InstallmentRow> rows() {
        return List.copyOf(rows);
    }
}
