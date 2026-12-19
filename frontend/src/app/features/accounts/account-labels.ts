import { AccountType, Currency, LedgerEntryType } from '../../core/api/models';

/** Translation keys; same name for the same thing everywhere (UI-GUIDELINES: Copy). */
export const ACCOUNT_TYPE_KEYS: Record<AccountType, string> = {
  CAJA_AHORRO: 'accounts.type.CAJA_AHORRO',
  CUENTA_CORRIENTE: 'accounts.type.CUENTA_CORRIENTE'
};

export const ENTRY_TYPE_KEYS: Record<LedgerEntryType, string> = {
  DEPOSIT: 'accounts.entryType.DEPOSIT',
  WITHDRAWAL: 'accounts.entryType.WITHDRAWAL',
  TRANSFER_IN: 'accounts.entryType.TRANSFER_IN',
  TRANSFER_OUT: 'accounts.entryType.TRANSFER_OUT',
  TRANSFER_REVERSAL: 'accounts.entryType.TRANSFER_REVERSAL',
  FIXED_DEPOSIT_DEBIT: 'accounts.entryType.FIXED_DEPOSIT_DEBIT',
  FIXED_DEPOSIT_PAYOUT: 'accounts.entryType.FIXED_DEPOSIT_PAYOUT',
  PAYMENT_DEBIT: 'accounts.entryType.PAYMENT_DEBIT',
  LOAN_DISBURSEMENT: 'accounts.entryType.LOAN_DISBURSEMENT',
  LOAN_INSTALLMENT: 'accounts.entryType.LOAN_INSTALLMENT',
  CARD_PAYMENT: 'accounts.entryType.CARD_PAYMENT'
};

export const UNKNOWN_ENTRY_TYPE_KEY = 'accounts.entryType.default';

/** Key of the label of an entry type; an unknown backend value never leaks (generic label). */
export function entryTypeKey(type: string): string {
  return (ENTRY_TYPE_KEYS as Record<string, string>)[type] ?? UNKNOWN_ENTRY_TYPE_KEY;
}

export const CURRENCY_KEYS: Record<Currency, string> = {
  ARS: 'accounts.currency.ARS',
  USD: 'accounts.currency.USD'
};
