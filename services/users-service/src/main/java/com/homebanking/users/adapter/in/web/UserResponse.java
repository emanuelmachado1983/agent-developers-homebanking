package com.homebanking.users.adapter.in.web;

import com.homebanking.users.domain.User;

import java.time.Instant;
import java.util.UUID;

/** Public view of a user: no DNI, no password hash. {@link #toString()} hides email and full name (D-001-04). */
record UserResponse(UUID id, String email, String fullName, Instant registeredAt) {

    static UserResponse from(User user) {
        return new UserResponse(user.id(), user.email(), user.fullName(), user.registeredAt());
    }

    @Override
    public String toString() {
        return "UserResponse[id=" + id + ", email=***, fullName=***, registeredAt=" + registeredAt + "]";
    }
}
