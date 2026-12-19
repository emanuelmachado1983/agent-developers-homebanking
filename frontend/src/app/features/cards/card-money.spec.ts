import {
  compareAmounts,
  fromCents,
  installmentMinimum,
  isPositive,
  isZero,
  meetsInstallmentMinimum,
  remainingMinimum,
  splitInstallments,
  toCents,
  tryToCents
} from './card-money';

describe('card-money', () => {
  describe('cents', () => {
    it('parses API strings into integer cents and back, with 2 decimals', () => {
      expect(toCents('1000.00')).toBe(100000n);
      expect(toCents('0.05')).toBe(5n);
      expect(toCents('12.5')).toBe(1250n);
      expect(toCents('7')).toBe(700n);
      expect(toCents('-3.20')).toBe(-320n);
      expect(fromCents(100000n)).toBe('1000.00');
      expect(fromCents(5n)).toBe('0.05');
      expect(fromCents(-320n)).toBe('-3.20');
    });

    it('is exact where floating point is not (0.1 + 0.2, big amounts)', () => {
      expect(toCents('0.10') + toCents('0.20')).toBe(toCents('0.30'));
      expect(fromCents(toCents('9007199254740993.01'))).toBe('9007199254740993.01');
    });

    it('rejects text that is not an amount', () => {
      expect(() => toCents('1,5')).toThrow();
      expect(() => toCents('abc')).toThrow();
      expect(() => toCents('1.234')).toThrow();
      expect(tryToCents('x')).toBeNull();
      expect(tryToCents(null)).toBeNull();
      expect(tryToCents('1.5')).toBe(150n);
    });
  });

  describe('splitInstallments (SPEC-016 split)', () => {
    // AC-017-04, AC-017-10
    it('splits the four SPEC-016 examples exactly', () => {
      expect(splitInstallments('1000.00', 3)).toEqual(['333.33', '333.33', '333.34']);
      expect(splitInstallments('100.00', 6)).toEqual(['16.67', '16.67', '16.67', '16.67', '16.67', '16.65']);
      const twelve = splitInstallments('500.00', 12);
      expect(twelve.slice(0, 11)).toEqual(Array(11).fill('41.67'));
      expect(twelve[11]).toBe('41.63');
      expect(splitInstallments('250.00', 1)).toEqual(['250.00']);
    });

    it('handles odd cents', () => {
      expect(splitInstallments('10.01', 3)).toEqual(['3.34', '3.34', '3.33']);
      expect(splitInstallments('3.00', 3)).toEqual(['1.00', '1.00', '1.00']);
    });

    it('rounds HALF_EVEN on exact ties', () => {
      // 0.50 / 4 = 12.5 cents -> 12 (even); last = 50 - 3 * 12 = 14
      expect(splitInstallments('0.50', 4)).toEqual(['0.12', '0.12', '0.12', '0.14']);
      // 0.30 / 4 = 7.5 cents -> 8 (even); last = 30 - 3 * 8 = 6
      expect(splitInstallments('0.30', 4)).toEqual(['0.08', '0.08', '0.08', '0.06']);
    });

    it('always adds up to the amount', () => {
      for (const amount of ['1.00', '999.99', '12345.67', '0.01']) {
        for (const n of [1, 3, 6, 12]) {
          const rows = splitInstallments(amount, n);
          expect(rows.length).toBe(n);
          expect(rows.reduce((sum, row) => sum + toCents(row), 0n)).toBe(toCents(amount));
        }
      }
    });
  });

  describe('remainingMinimum', () => {
    // AC-017-08
    it('is the minimum when nothing was paid', () => {
      expect(remainingMinimum('2300.00', '0.00', '11500.00')).toBe('2300.00');
    });

    it('subtracts what was already paid since the closing', () => {
      expect(remainingMinimum('2300.00', '1000.00', '10500.00')).toBe('1300.00');
    });

    it('is 0.00 once the minimum is covered', () => {
      expect(remainingMinimum('2300.00', '2300.00', '9200.00')).toBe('0.00');
      expect(remainingMinimum('2300.00', '5000.00', '6500.00')).toBe('0.00');
    });

    it('is capped by the outstanding balance', () => {
      expect(remainingMinimum('2300.00', '0.00', '1500.00')).toBe('1500.00');
    });
  });

  describe('comparisons', () => {
    it('compares in cents, not as text or floats', () => {
      expect(compareAmounts('10.00', '9.99')).toBe(1);
      expect(compareAmounts('9.99', '10.00')).toBe(-1);
      expect(compareAmounts('10.0', '10.00')).toBe(0);
      expect(compareAmounts('1000000.00', '999999.99')).toBe(1);
      expect(isZero('0.00')).toBeTrue();
      expect(isZero('0.01')).toBeFalse();
      expect(isPositive('0.01')).toBeTrue();
    });

    it('checks the minimum per installment (amount >= n x 1.00)', () => {
      expect(meetsInstallmentMinimum('3.00', 3)).toBeTrue();
      expect(meetsInstallmentMinimum('2.99', 3)).toBeFalse();
      expect(meetsInstallmentMinimum('11.99', 12)).toBeFalse();
      expect(meetsInstallmentMinimum('12.00', 12)).toBeTrue();
      expect(meetsInstallmentMinimum('0.01', 1)).toBeTrue();
      expect(installmentMinimum(6)).toBe('6.00');
    });
  });
});
