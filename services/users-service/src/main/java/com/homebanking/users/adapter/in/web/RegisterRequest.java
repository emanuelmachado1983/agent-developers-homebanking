package com.homebanking.users.adapter.in.web;

/** Body of POST /api/auth/register. Validated by the domain (every failing field reported). Hides DNI and password. */
record RegisterRequest(String email, String fullName, String dni, String password) {

    @Override
    public String toString() {
        return "RegisterRequest[email=***, fullName=***, dni=***, password=***]";
    }
}
