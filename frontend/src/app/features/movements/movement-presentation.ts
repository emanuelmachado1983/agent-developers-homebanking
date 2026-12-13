import { MovementResponse } from '../../core/api/models';
import { TranslationRef } from '../../core/errors/error-messages';
import { AccountNumberPipe } from '../../shared/pipes/account-number.pipe';

const accountNumber = new AccountNumberPipe();

/** Translation of the other account of a transfer movement; null for movements that are not transfers. */
export function counterpartyText(movement: MovementResponse): TranslationRef | null {
  const transfer = movement.transfer;
  if (!transfer) {
    return null;
  }
  const other = transfer.counterpartyAccountNumber;
  if (!other) {
    return { key: 'movements.counterparty.processing' };
  }
  const formatted = accountNumber.transform(other);
  switch (movement.entryType) {
    case 'TRANSFER_OUT':
      return { key: 'movements.counterparty.to', params: { account: formatted } };
    case 'TRANSFER_IN':
      return { key: 'movements.counterparty.from', params: { account: formatted } };
    case 'TRANSFER_REVERSAL':
      return { key: 'movements.counterparty.reversal', params: { account: formatted } };
    default:
      return { key: 'movements.counterparty.other', params: { account: formatted } };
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
