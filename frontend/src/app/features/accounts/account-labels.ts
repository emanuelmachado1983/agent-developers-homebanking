import { AccountType, Currency, LedgerEntryType } from '../../core/api/models';

/** Same name for the same thing everywhere (UI-GUIDELINES: Copy). */
export const ACCOUNT_TYPE_LABELS: Record<AccountType, string> = {
  CAJA_AHORRO: 'Caja de ahorro',
  CUENTA_CORRIENTE: 'Cuenta corriente'
};

export const ENTRY_TYPE_LABELS: Record<LedgerEntryType, string> = {
  DEPOSIT: 'Depósito',
  WITHDRAWAL: 'Retiro',
  TRANSFER_IN: 'Transferencia recibida',
  TRANSFER_OUT: 'Transferencia enviada',
  TRANSFER_REVERSAL: 'Devolución de transferencia'
};

export function entryTypeLabel(type: string): string {
  return (ENTRY_TYPE_LABELS as Record<string, string>)[type] ?? 'Movimiento';
}

export const CURRENCY_LABELS: Record<Currency, string> = {
  ARS: 'Pesos (ARS)',
  USD: 'Dólares (USD)'
};
