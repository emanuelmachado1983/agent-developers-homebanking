import { effect, untracked } from '@angular/core';
import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';
import { Language } from '../../core/i18n/language.service';

/** Decimal separator typed by the user, per language: `,` in Spanish, `.` in English. Never a thousands separator. */
export const DECIMAL_SEPARATORS: Record<Language, ',' | '.'> = { es: ',', en: '.' };

const AMOUNT_PATTERNS: Record<Language, RegExp> = {
  es: /^\d+(,\d{1,2})?$/,
  en: /^\d+(\.\d{1,2})?$/
};

/** Reads the active language each time it validates, so a language change only needs `updateValueAndValidity()`. */
export type LanguageGetter = () => Language;

/** Accepts digits with an optional decimal separator of the active language and at most 2 decimal places. */
export function amountFormatValidator(language: LanguageGetter): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const value = control.value;
    if (value === null || value === undefined || value === '') {
      return null;
    }
    const raw = String(value).trim();
    if (!AMOUNT_PATTERNS[language()].test(raw)) {
      return { amountFormat: true };
    }
    return null;
  };
}

export function amountGreaterThanZeroValidator(language: LanguageGetter): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const normalized = normalizeAmount(control.value, language());
    if (normalized === null) {
      return null;
    }
    return Number(normalized) > 0 ? null : { amountNotPositive: true };
  };
}

export function amountMaxValidator(max: number, language: LanguageGetter): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const normalized = normalizeAmount(control.value, language());
    if (normalized === null) {
      return null;
    }
    return Number(normalized) <= max ? null : { amountTooLarge: true };
  };
}

/**
 * Converts a user-typed amount (decimal separator of the language) to the API's string format: `.` and 2 decimals.
 * Returns null when the text is not valid for that language.
 */
export function normalizeAmount(value: unknown, language: Language): string | null {
  if (value === null || value === undefined || value === '') {
    return null;
  }
  const raw = String(value).trim();
  if (!AMOUNT_PATTERNS[language].test(raw)) {
    return null;
  }
  const [intPart, decPart = ''] = raw.split(DECIMAL_SEPARATORS[language]);
  return `${intPart}.${decPart.padEnd(2, '0')}`;
}

/** Re-runs the amount validators when the language changes (a typed `1500,50` is wrong in English). Injection context. */
export function revalidateOnLanguageChange(language: LanguageGetter, control: AbstractControl): void {
  effect(() => {
    language();
    untracked(() => control.updateValueAndValidity());
  });
}
