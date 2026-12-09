import { FormControl } from '@angular/forms';
import { amountFormatValidator, amountGreaterThanZeroValidator, amountMaxValidator, normalizeAmount } from './amount.validator';

describe('amount validators', () => {
  describe('amountFormatValidator', () => {
    const validator = amountFormatValidator();

    it('accepts up to 2 decimals with . or , separator', () => {
      expect(validator(new FormControl('10'))).toBeNull();
      expect(validator(new FormControl('10.5'))).toBeNull();
      expect(validator(new FormControl('10.50'))).toBeNull();
      expect(validator(new FormControl('10,50'))).toBeNull();
    });

    it('rejects more than 2 decimals', () => {
      expect(validator(new FormControl('10.555'))).toEqual({ amountFormat: true });
    });

    it('rejects non-numeric input', () => {
      expect(validator(new FormControl('abc'))).toEqual({ amountFormat: true });
    });

    it('accepts empty values (required is a separate validator)', () => {
      expect(validator(new FormControl(''))).toBeNull();
    });
  });

  describe('amountGreaterThanZeroValidator', () => {
    const validator = amountGreaterThanZeroValidator();

    it('rejects 0', () => {
      expect(validator(new FormControl('0'))).toEqual({ amountNotPositive: true });
    });

    it('accepts a positive amount', () => {
      expect(validator(new FormControl('0.01'))).toBeNull();
    });
  });

  describe('amountMaxValidator', () => {
    const validator = amountMaxValidator(1_000_000);

    it('accepts exactly the max', () => {
      expect(validator(new FormControl('1000000'))).toBeNull();
    });

    it('rejects above the max', () => {
      expect(validator(new FormControl('1000000.01'))).toEqual({ amountTooLarge: true });
    });
  });

  describe('normalizeAmount', () => {
    it('pads a whole number to 2 decimals', () => {
      expect(normalizeAmount('10')).toBe('10.00');
    });

    it('pads a single decimal to 2 decimals', () => {
      expect(normalizeAmount('10.5')).toBe('10.50');
    });

    it('converts a comma separator to a dot', () => {
      expect(normalizeAmount('10,5')).toBe('10.50');
    });

    it('returns null for invalid input', () => {
      expect(normalizeAmount('abc')).toBeNull();
      expect(normalizeAmount('')).toBeNull();
      expect(normalizeAmount(null)).toBeNull();
    });
  });
});
