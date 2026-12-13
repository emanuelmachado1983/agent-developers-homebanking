import { FormControl } from '@angular/forms';
import {
  amountFormatValidator,
  amountGreaterThanZeroValidator,
  amountMaxValidator,
  normalizeAmount
} from './amount.validator';

describe('amount validators', () => {
  describe('amountFormatValidator', () => {
    const es = amountFormatValidator(() => 'es');
    const en = amountFormatValidator(() => 'en');

    // AC-009-07
    it('es accepts a comma decimal separator and rejects a dot', () => {
      expect(es(new FormControl('10'))).toBeNull();
      expect(es(new FormControl('10,5'))).toBeNull();
      expect(es(new FormControl('1500,50'))).toBeNull();
      expect(es(new FormControl('1500.50'))).toEqual({ amountFormat: true });
    });

    // AC-009-07
    it('en accepts a dot decimal separator and rejects a comma', () => {
      expect(en(new FormControl('10'))).toBeNull();
      expect(en(new FormControl('10.5'))).toBeNull();
      expect(en(new FormControl('1500.50'))).toBeNull();
      expect(en(new FormControl('1500,50'))).toEqual({ amountFormat: true });
    });

    it('rejects thousands separators and more than 2 decimals in both languages', () => {
      expect(es(new FormControl('1.500,50'))).toEqual({ amountFormat: true });
      expect(en(new FormControl('1,500.50'))).toEqual({ amountFormat: true });
      expect(es(new FormControl('10,555'))).toEqual({ amountFormat: true });
      expect(en(new FormControl('10.555'))).toEqual({ amountFormat: true });
    });

    it('rejects non-numeric input', () => {
      expect(en(new FormControl('abc'))).toEqual({ amountFormat: true });
    });

    it('accepts empty values (required is a separate validator)', () => {
      expect(en(new FormControl(''))).toBeNull();
    });

    it('re-evaluates with the current language each time it runs', () => {
      let lang: 'es' | 'en' = 'es';
      const validator = amountFormatValidator(() => lang);
      const control = new FormControl('1500,50');
      expect(validator(control)).toBeNull();
      lang = 'en';
      expect(validator(control)).toEqual({ amountFormat: true });
    });
  });

  describe('amountGreaterThanZeroValidator', () => {
    const validator = amountGreaterThanZeroValidator(() => 'en');

    it('rejects 0', () => {
      expect(validator(new FormControl('0'))).toEqual({ amountNotPositive: true });
    });

    it('accepts a positive amount', () => {
      expect(validator(new FormControl('0.01'))).toBeNull();
    });
  });

  describe('amountMaxValidator', () => {
    const validator = amountMaxValidator(1_000_000, () => 'en');

    it('accepts exactly the max', () => {
      expect(validator(new FormControl('1000000'))).toBeNull();
    });

    it('rejects above the max', () => {
      expect(validator(new FormControl('1000000.01'))).toEqual({ amountTooLarge: true });
    });
  });

  describe('normalizeAmount', () => {
    it('pads a whole number to 2 decimals', () => {
      expect(normalizeAmount('10', 'en')).toBe('10.00');
    });

    // AC-009-07
    it('sends "1500.50" for 1500,50 in es and 1500.50 in en', () => {
      expect(normalizeAmount('1500,50', 'es')).toBe('1500.50');
      expect(normalizeAmount('1500.50', 'en')).toBe('1500.50');
    });

    it('pads a single decimal to 2 decimals', () => {
      expect(normalizeAmount('10,5', 'es')).toBe('10.50');
      expect(normalizeAmount('10.5', 'en')).toBe('10.50');
    });

    it('returns null for the other language separator and for invalid input', () => {
      expect(normalizeAmount('1500.50', 'es')).toBeNull();
      expect(normalizeAmount('1500,50', 'en')).toBeNull();
      expect(normalizeAmount('abc', 'en')).toBeNull();
      expect(normalizeAmount('', 'en')).toBeNull();
      expect(normalizeAmount(null, 'en')).toBeNull();
    });
  });
});
