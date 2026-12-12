import { MovementResponse } from '../../core/api/models';
import { AccountNumberPipe } from '../../shared/pipes/account-number.pipe';

const accountNumber = new AccountNumberPipe();

/** Text about the other account of a transfer movement; null for movements that are not transfers. */
export function counterpartyText(movement: MovementResponse): string | null {
  const transfer = movement.transfer;
  if (!transfer) {
    return null;
  }
  const other = transfer.counterpartyAccountNumber;
  if (!other) {
    return 'Procesando…';
  }
  const formatted = accountNumber.transform(other);
  switch (movement.entryType) {
    case 'TRANSFER_OUT':
      return `A ${formatted}`;
    case 'TRANSFER_IN':
      return `De ${formatted}`;
    case 'TRANSFER_REVERSAL':
      return `Devolución de la transferencia a ${formatted}`;
    default:
      return formatted;
  }
}

/** Sign shown before an amount. The net total is only inspected as text, never computed. */
export type SignKind = 'positive' | 'negative' | 'zero';

export function netSign(net: string): SignKind {
  if (/^-?0+(\.0+)?$/.test(net)) {
    return 'zero';
  }
  return net.startsWith('-') ? 'negative' : 'positive';
}

/** Net without its leading "-" so the sign can be drawn separately ("−"). */
export function withoutSign(amount: string): string {
  return amount.startsWith('-') ? amount.slice(1) : amount;
}
