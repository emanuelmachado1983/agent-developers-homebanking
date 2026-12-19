import { ENTRY_TYPE_KEYS, UNKNOWN_ENTRY_TYPE_KEY, entryTypeKey } from './account-labels';

describe('entryTypeKey', () => {
  it('maps every backend entry type to its key', () => {
    for (const [type, key] of Object.entries(ENTRY_TYPE_KEYS)) {
      expect(entryTypeKey(type)).toBe(key);
      expect(key).toBe(`accounts.entryType.${type}`);
    }
  });

  // AC-011-07
  it('has the labels of the two fixed deposit entry types', () => {
    expect(entryTypeKey('FIXED_DEPOSIT_DEBIT')).toBe('accounts.entryType.FIXED_DEPOSIT_DEBIT');
    expect(entryTypeKey('FIXED_DEPOSIT_PAYOUT')).toBe('accounts.entryType.FIXED_DEPOSIT_PAYOUT');
  });

  // AC-013-06
  it('has the label of the payment entry type', () => {
    expect(entryTypeKey('PAYMENT_DEBIT')).toBe('accounts.entryType.PAYMENT_DEBIT');
  });

  // AC-015-07
  it('has the labels of the two loan entry types', () => {
    expect(entryTypeKey('LOAN_DISBURSEMENT')).toBe('accounts.entryType.LOAN_DISBURSEMENT');
    expect(entryTypeKey('LOAN_INSTALLMENT')).toBe('accounts.entryType.LOAN_INSTALLMENT');
  });

  // AC-017-09
  it('has the label of the card payment entry type', () => {
    expect(entryTypeKey('CARD_PAYMENT')).toBe('accounts.entryType.CARD_PAYMENT');
  });

  it('never leaks an unknown raw value', () => {
    expect(entryTypeKey('SOMETHING_NEW')).toBe(UNKNOWN_ENTRY_TYPE_KEY);
  });
});
