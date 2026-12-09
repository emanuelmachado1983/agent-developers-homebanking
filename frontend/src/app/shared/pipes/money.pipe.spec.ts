import { MoneyPipe } from './money.pipe';

describe('MoneyPipe', () => {
  let pipe: MoneyPipe;

  beforeEach(() => {
    pipe = new MoneyPipe();
  });

  it('formats ARS amounts with the $ symbol and es-AR grouping', () => {
    expect(pipe.transform('1500.50', 'ARS')).toBe('$ 1.500,50');
  });

  it('formats USD amounts with the US$ symbol', () => {
    expect(pipe.transform('100.00', 'USD')).toBe('US$ 100,00');
  });

  it('uses a non-breaking space between the symbol and the number', () => {
    expect(pipe.transform('1.00', 'ARS')).toContain(' ');
    expect(pipe.transform('1.00', 'ARS')).not.toContain(' ');
  });

  it('always shows 2 decimals', () => {
    expect(pipe.transform('10', 'ARS')).toBe('$ 10,00');
  });

  it('returns an empty string for null/undefined/empty values', () => {
    expect(pipe.transform(null, 'ARS')).toBe('');
    expect(pipe.transform(undefined, 'ARS')).toBe('');
    expect(pipe.transform('', 'ARS')).toBe('');
  });
});
