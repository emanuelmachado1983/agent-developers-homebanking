package com.homebanking.users.adapter.in.web;

/** Body of POST /api/auth/login. Hides the password. */
record LoginRequest(String email, String password) {

    @Override
    public String toString() {
        return "LoginRequest[email=***, password=***]";
    }
}
