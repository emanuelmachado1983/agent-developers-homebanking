import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';

/** Accepts digits with an optional `,` or `.` decimal separator and at most 2 decimal places. */
const AMOUNT_PATTERN = /^\d+([.,]\d{1,2})?$/;

export function amountFormatValidator(): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const value = control.value;
    if (value === null || value === undefined || value === '') {
      return null;
    }
    const raw = String(value).trim();
    if (!AMOUNT_PATTERN.test(raw)) {
      return { amountFormat: true };
    }
    return null;
  };
}

export function amountGreaterThanZeroValidator(): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const normalized = normalizeAmount(control.value);
    if (normalized === null) {
      return null;
    }
    return Number(normalized) > 0 ? null : { amountNotPositive: true };
  };
}

export function amountMaxValidator(max: number): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const normalized = normalizeAmount(control.value);
    if (normalized === null) {
      return null;
    }
    return Number(normalized) <= max ? null : { amountTooLarge: true };
  };
}

/** Converts a user-typed amount (possibly with `,` as decimal separator) to the API's string format with 2 decimals. */
export function normalizeAmount(value: unknown): string | null {
  if (value === null || value === undefined || value === '') {
    return null;
  }
  const raw = String(value).trim().replace(',', '.');
  if (!/^\d+(\.\d{1,2})?$/.test(raw)) {
    return null;
  }
  const [intPart, decPart = ''] = raw.split('.');
  const paddedDecimals = decPart.padEnd(2, '0');
  return `${intPart}.${paddedDecimals}`;
}
