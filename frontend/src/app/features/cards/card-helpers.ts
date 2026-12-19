import { CardLastStatement, CardResponse, MerchantCategory } from '../../core/api/models';
import { isZero } from './card-money';

/** Installment options of the purchase form. No API for them: they match the default of SPEC-016 (D-017-06). */
export const INSTALLMENT_OPTIONS: readonly number[] = [1, 3, 6, 12];

export const CARD_CATEGORIES: readonly MerchantCategory[] = [
  'SUPERMARKET',
  'ELECTRONICS',
  'FUEL',
  'RESTAURANT',
  'CLOTHING',
  'TRAVEL',
  'ENTERTAINMENT',
  'HEALTH'
];

const CATEGORY_ICONS: Record<MerchantCategory, string> = {
  SUPERMARKET: 'shopping_cart',
  ELECTRONICS: 'devices',
  FUEL: 'local_gas_station',
  RESTAURANT: 'restaurant',
  CLOTHING: 'checkroom',
  TRAVEL: 'flight',
  ENTERTAINMENT: 'movie',
  HEALTH: 'local_pharmacy'
};

function isKnownCategory(category: string | null | undefined): category is MerchantCategory {
  return !!category && (CARD_CATEGORIES as readonly string[]).includes(category);
}

/** Translation key of a merchant category; an unknown backend value never leaks (generic label). */
export function categoryKey(category: string | null | undefined): string {
  return isKnownCategory(category) ? `cards.category.${category}` : 'cards.category.default';
}

/** Material Symbol of a merchant category. */
export function categoryIcon(category: string | null | undefined): string {
  return isKnownCategory(category) ? CATEGORY_ICONS[category] : 'storefront';
}

export type StatementState = 'PAID' | 'MINIMUM_COVERED' | 'OVERDUE' | 'DUE';

/** Chip of the last statement: paid, minimum paid, overdue or due (SPEC-017). */
export function statementState(statement: CardLastStatement, now: Date = new Date()): StatementState {
  if (isZero(statement.outstanding)) {
    return 'PAID';
  }
  if (statement.minimumCovered) {
    return 'MINIMUM_COVERED';
  }
  return new Date(statement.dueAt).getTime() < now.getTime() ? 'OVERDUE' : 'DUE';
}

/** The last statement has something left to pay. */
export function hasOutstanding(card: Pick<CardResponse, 'lastStatement'>): boolean {
  const last = card.lastStatement;
  return !!last && !isZero(last.outstanding);
}

export const STATEMENT_STATE_KEYS: Record<StatementState, string> = {
  PAID: 'cards.statementState.PAID',
  MINIMUM_COVERED: 'cards.statementState.MINIMUM_COVERED',
  OVERDUE: 'cards.statementState.OVERDUE',
  DUE: 'cards.statementState.DUE'
};
