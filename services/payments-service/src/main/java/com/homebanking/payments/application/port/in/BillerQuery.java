package com.homebanking.payments.application.port.in;

import com.homebanking.payments.domain.Biller;

import java.util.List;

public interface BillerQuery {

    /** The catalog ordered by name. */
    List<Biller> billers();
}
