package com.homebanking.payments.application.service;

import com.homebanking.payments.application.port.in.BillerQuery;
import com.homebanking.payments.domain.Biller;
import com.homebanking.payments.domain.BillerCatalog;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class BillerQueryService implements BillerQuery {

    private final BillerCatalog catalog;

    public BillerQueryService(BillerCatalog catalog) {
        this.catalog = catalog;
    }

    @Override
    public List<Biller> billers() {
        return catalog.all();
    }
}
