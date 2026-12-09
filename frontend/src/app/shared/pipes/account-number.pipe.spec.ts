import { AccountNumberPipe } from './account-number.pipe';

describe('AccountNumberPipe', () => {
  let pipe: AccountNumberPipe;

  beforeEach(() => {
    pipe = new AccountNumberPipe();
  });

  it('groups a 10-digit account number as 0000 000 001', () => {
    expect(pipe.transform('0000000001')).toBe('0000 000 001');
  });

  it('returns the value unchanged when it is not 10 digits', () => {
    expect(pipe.transform('123')).toBe('123');
  });

  it('returns an empty string for null/undefined', () => {
    expect(pipe.transform(null)).toBe('');
    expect(pipe.transform(undefined)).toBe('');
  });
});
