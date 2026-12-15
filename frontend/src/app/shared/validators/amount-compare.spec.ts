import { isAmountGreater } from './amount-compare';

describe('isAmountGreater', () => {
  it('compares decimal strings without converting them to numbers', () => {
    expect(isAmountGreater('1500.51', '1500.50')).toBeTrue();
    expect(isAmountGreater('1500.50', '1500.50')).toBeFalse();
    expect(isAmountGreater('999.99', '1000.00')).toBeFalse();
    expect(isAmountGreater('1000000.00', '999999.99')).toBeTrue();
    expect(isAmountGreater('10.5', '10.50')).toBeFalse();
    expect(isAmountGreater('0100.00', '99.99')).toBeTrue();
    expect(isAmountGreater('9007199254740993.01', '9007199254740993.00')).toBeTrue();
  });
});
