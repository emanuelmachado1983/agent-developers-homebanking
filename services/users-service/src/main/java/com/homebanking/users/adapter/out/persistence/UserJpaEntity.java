package com.homebanking.users.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "users", uniqueConstraints = {
        @UniqueConstraint(name = UserJpaEntity.UK_EMAIL, columnNames = "email"),
        @UniqueConstraint(name = UserJpaEntity.UK_DNI, columnNames = "dni")})
class UserJpaEntity {

    static final String UK_EMAIL = "uk_users_email";
    static final String UK_DNI = "uk_users_dni";

    @Id
    private UUID id;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    @Column(nullable = false, length = 8)
    private String dni;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "registered_at", nullable = false)
    private Instant registeredAt;

    protected UserJpaEntity() {
    }

    UserJpaEntity(UUID id, String email, String fullName, String dni, String passwordHash, Instant registeredAt) {
        this.id = id;
        this.email = email;
        this.fullName = fullName;
        this.dni = dni;
        this.passwordHash = passwordHash;
        this.registeredAt = registeredAt;
    }

    UUID getId() {
        return id;
    }

    String getEmail() {
        return email;
    }

    String getFullName() {
        return fullName;
    }

    String getDni() {
        return dni;
    }

    String getPasswordHash() {
        return passwordHash;
    }

    Instant getRegisteredAt() {
        return registeredAt;
    }

    @Override
    public String toString() {
        return "UserJpaEntity[id=" + id + "]";
    }
}
