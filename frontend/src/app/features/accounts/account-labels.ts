import { AccountType, Currency } from '../../core/api/models';

/** Same name for the same thing everywhere (UI-GUIDELINES: Copy). */
export const ACCOUNT_TYPE_LABELS: Record<AccountType, string> = {
  CAJA_AHORRO: 'Caja de ahorro',
  CUENTA_CORRIENTE: 'Cuenta corriente'
};

export const CURRENCY_LABELS: Record<Currency, string> = {
  ARS: 'Pesos (ARS)',
  USD: 'Dólares (USD)'
};
