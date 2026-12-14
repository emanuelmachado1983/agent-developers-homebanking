package com.homebanking.payments.adapter.out.persistence;

import com.homebanking.payments.application.port.in.PaymentsPage;
import com.homebanking.payments.application.port.out.PaymentPort;
import com.homebanking.payments.domain.Payment;
import com.homebanking.payments.domain.PaymentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
class PaymentPersistenceAdapter implements PaymentPort {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final SpringDataPaymentRepository repository;

    PaymentPersistenceAdapter(SpringDataPaymentRepository repository) {
        this.repository = repository;
    }

    @Override
    public Payment save(Payment payment) {
        PaymentJpaEntity entity = repository.findById(payment.id())
                .map(existing -> {
                    existing.apply(payment);
                    return existing;
                })
                .orElseGet(() -> PaymentJpaEntity.from(payment));
        return repository.save(entity).toDomain();
    }

    @Override
    public Optional<Payment> findById(UUID id) {
        return repository.findById(id).map(PaymentJpaEntity::toDomain);
    }

    @Override
    public Optional<Payment> findByIdForUpdate(UUID id) {
        return repository.findByIdForUpdate(id).map(PaymentJpaEntity::toDomain);
    }

    @Override
    public List<UUID> findTimedOutIds(Instant now, int limit) {
        List<PaymentStatus> waiting = Arrays.stream(PaymentStatus.values()).filter(PaymentStatus::isWaiting).toList();
        return repository.findTimedOutIds(waiting, now, PageRequest.of(0, limit));
    }

    @Override
    public PaymentsPage findByOwner(UUID ownerId, int page, int size) {
        Page<PaymentJpaEntity> result = repository.findByOwnerId(ownerId, PageRequest.of(page, size, NEWEST_FIRST));
        return new PaymentsPage(result.getContent().stream().map(PaymentJpaEntity::toDomain).toList(), page, size,
                result.getTotalElements(), result.getTotalPages());
    }
}
