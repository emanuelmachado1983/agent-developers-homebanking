import { LedgerEntryType } from '../../core/api/models';
import { formatDay, parseDay } from './utc-range';

/** Entry types in the order shown in the filter. */
export const MOVEMENT_TYPE_ORDER: readonly LedgerEntryType[] = [
  'DEPOSIT',
  'WITHDRAWAL',
  'TRANSFER_OUT',
  'TRANSFER_IN',
  'TRANSFER_REVERSAL',
  'FIXED_DEPOSIT_DEBIT',
  'FIXED_DEPOSIT_PAYOUT',
  'PAYMENT_DEBIT',
  'LOAN_DISBURSEMENT',
  'LOAN_INSTALLMENT',
  'CARD_PAYMENT'
];

export interface DayPeriod {
  /** Local day `YYYY-MM-DD`, included. */
  from: string;
  /** Local day `YYYY-MM-DD`, included. */
  to: string;
}

export interface MovementFilters {
  /** Account number, or null for all accounts. */
  account: string | null;
  /** Explicit period, or null for the default one (last 30 days). */
  period: DayPeriod | null;
  types: LedgerEntryType[];
}

export const DEFAULT_FILTERS: MovementFilters = { account: null, period: null, types: [] };

export type PeriodPreset = 'last7' | 'last30' | 'thisMonth' | 'previousMonth';

/** `labelKey` is a translation key. */
export const PERIOD_PRESETS: readonly { id: PeriodPreset; labelKey: string }[] = [
  { id: 'last7', labelKey: 'movements.filters.presets.last7Days' },
  { id: 'last30', labelKey: 'movements.filters.presets.last30Days' },
  { id: 'thisMonth', labelKey: 'movements.filters.presets.thisMonth' },
  { id: 'previousMonth', labelKey: 'movements.filters.presets.previousMonth' }
];

/** Minimal read-only view of the router's query params (Angular's ParamMap fits). */
export interface QueryParamReader {
  get(name: string): string | null;
  getAll(name: string): string[];
}

/** Local days of a preset, relative to `today` (the Date constructor does the calendar arithmetic). */
export function presetPeriod(preset: PeriodPreset, today: Date): DayPeriod {
  const y = today.getFullYear();
  const m = today.getMonth();
  const d = today.getDate();
  switch (preset) {
    case 'last7':
      return { from: formatDay(new Date(y, m, d - 6)), to: formatDay(today) };
    case 'last30':
      return { from: formatDay(new Date(y, m, d - 29)), to: formatDay(today) };
    case 'thisMonth':
      return { from: formatDay(new Date(y, m, 1)), to: formatDay(today) };
    case 'previousMonth':
      return { from: formatDay(new Date(y, m - 1, 1)), to: formatDay(new Date(y, m, 0)) };
  }
}

/** The period used when the URL has none: the last 30 days including today (D-007-01). */
export function defaultPeriod(today: Date): DayPeriod {
  return presetPeriod('last30', today);
}

export function effectivePeriod(filters: MovementFilters, today: Date): DayPeriod {
  return filters.period ?? defaultPeriod(today);
}

/** Which preset (if any) is the current period. */
export function activePreset(filters: MovementFilters, today: Date): PeriodPreset | null {
  const period = effectivePeriod(filters, today);
  const found = PERIOD_PRESETS.find((p) => {
    const range = presetPeriod(p.id, today);
    return range.from === period.from && range.to === period.to;
  });
  return found?.id ?? null;
}

export function hasActiveFilters(filters: MovementFilters): boolean {
  return filters.account !== null || filters.period !== null || filters.types.length > 0;
}

function isEntryType(value: string): value is LedgerEntryType {
  return (MOVEMENT_TYPE_ORDER as readonly string[]).includes(value);
}

/**
 * Reads the filters from the URL. Anything malformed (bad account, bad or incomplete or reversed dates, a day after
 * today, an unknown type) is ignored and replaced by the default for that filter.
 */
export function parseFilters(params: QueryParamReader, today: Date): MovementFilters {
  const accountParam = params.get('account');
  const account = accountParam !== null && /^\d{10}$/.test(accountParam) ? accountParam : null;

  let period: DayPeriod | null = null;
  const fromParam = params.get('from');
  const toParam = params.get('to');
  if (fromParam !== null && toParam !== null) {
    const from = parseDay(fromParam);
    const to = parseDay(toParam);
    const todayDay = formatDay(today);
    // ISO days compare correctly as strings; this is ordering, not date arithmetic.
    if (from && to && fromParam <= toParam && toParam <= todayDay) {
      period = { from: fromParam, to: toParam };
    }
  }

  const rawTypes = params.getAll('type');
  let types: LedgerEntryType[] = [];
  if (rawTypes.every(isEntryType)) {
    types = MOVEMENT_TYPE_ORDER.filter((t) => rawTypes.includes(t));
  }

  return { account, period, types };
}

/** Query params for the URL: only what differs from the default. */
export function toQueryParams(filters: MovementFilters): Record<string, string | string[]> {
  const params: Record<string, string | string[]> = {};
  if (filters.account) {
    params['account'] = filters.account;
  }
  if (filters.period) {
    params['from'] = filters.period.from;
    params['to'] = filters.period.to;
  }
  if (filters.types.length > 0) {
    params['type'] = [...filters.types];
  }
  return params;
}

/** True when the URL already is exactly what `toQueryParams(filters)` would write (nothing malformed to clean up). */
export function isCanonicalUrl(params: QueryParamReader, filters: MovementFilters): boolean {
  const canonical = toQueryParams(filters);
  for (const key of ['account', 'from', 'to']) {
    const expected = (canonical[key] as string | undefined) ?? null;
    if (params.get(key) !== expected) {
      return false;
    }
  }
  const expectedTypes = ((canonical['type'] as string[] | undefined) ?? []).slice().sort();
  const actualTypes = params.getAll('type').slice().sort();
  return expectedTypes.length === actualTypes.length && expectedTypes.every((t, i) => t === actualTypes[i]);
}
