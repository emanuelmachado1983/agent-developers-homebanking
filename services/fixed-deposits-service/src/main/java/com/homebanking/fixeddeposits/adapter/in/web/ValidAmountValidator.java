package com.homebanking.fixeddeposits.adapter.in.web;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

class ValidAmountValidator implements ConstraintValidator<ValidAmount, String> {

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        try {
            AmountParser.parse(value);
            return true;
        } catch (RequestValidationException e) {
            // The messages are fixed texts of AmountParser/Money (no braces, no EL), so they are safe as templates.
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(e.getMessage()).addConstraintViolation();
            return false;
        }
    }
}
