package com.homebanking.transfers.adapter.in.web;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

class ValidAmountValidator implements ConstraintValidator<ValidAmount, String> {

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        try {
            AmountParser.parse(value);
            return true;
        } catch (RequestValidationException e) {
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(e.getMessage().replace("\\", "\\\\").replace("{", "\{")
                    .replace("}", "\}").replace("$", "\$")).addConstraintViolation();
            return false;
        }
    }
}
