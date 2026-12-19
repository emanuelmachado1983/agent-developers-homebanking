/**
 * The only money arithmetic of the frontend (SPEC-017, D-017-06): exact integer-cent arithmetic on the amount strings
 * of the API / the input. Never `parseFloat`, `Number` on decimals or floating point division.
 */

const AMOUNT = /^(-?)(\d+)(?:\.(\d{1,2}))?$/;

/** Cents of a decimal string like `1500.5` or `1500.50` (API format, `.` separator). Throws on anything else. */
export function toCents(amount: string): bigint {
  const match = AMOUNT.exec(amount.trim());
  if (!match) {
    throw new Error('Invalid amount');
  }
  const [, sign, integer, decimals = ''] = match;
  const cents = BigInt(integer) * 100n + BigInt(decimals.padEnd(2, '0'));
  return sign === '-' ? -cents : cents;
}

/** Same as `toCents`, but `null` when the text is not a valid amount. */
export function tryToCents(amount: string | null | undefined): bigint | null {
  if (amount == null || !AMOUNT.test(amount.trim())) {
    return null;
  }
  return toCents(amount);
}

/** Decimal string with exactly 2 decimals (API format) of an amount of cents. */
export function fromCents(cents: bigint): string {
  const negative = cents < 0n;
  const abs = negative ? -cents : cents;
  const integer = abs / 100n;
  const decimals = (abs % 100n).toString().padStart(2, '0');
  return `${negative ? '-' : ''}${integer}.${decimals}`;
}

/** Negative when `a < b`, 0 when equal, positive when `a > b`. */
export function compareAmounts(a: string, b: string): number {
  const diff = toCents(a) - toCents(b);
  return diff < 0n ? -1 : diff > 0n ? 1 : 0;
}

export function isZero(amount: string): boolean {
  return toCents(amount) === 0n;
}

export function isPositive(amount: string): boolean {
  return toCents(amount) > 0n;
}

/** Quotient of `cents / n` rounded HALF_EVEN (both positive). */
function divideHalfEven(cents: bigint, n: bigint): bigint {
  const quotient = cents / n;
  const remainder = cents % n;
  const twice = remainder * 2n;
  if (twice > n) {
    return quotient + 1n;
  }
  if (twice === n) {
    return quotient % 2n === 0n ? quotient : quotient + 1n;
  }
  return quotient;
}

/**
 * The SPEC-016 split of an amount in `n` installments: the first `n - 1` are `roundHalfEven(cents / n)` and the last
 * is what is left (`cents - (n - 1) * share`). A preview: the result screen shows the rows of the API.
 */
export function splitInstallments(amount: string, n: number): string[] {
  const count = BigInt(n);
  const total = toCents(amount);
  const share = divideHalfEven(total, count);
  const last = total - (count - 1n) * share;
  return Array.from({ length: n }, (_, index) => fromCents(index === n - 1 ? last : share));
}

/** True when every installment is at least 1.00 (`amount >= n * 1.00`); always true for a single payment. */
export function meetsInstallmentMinimum(amount: string, n: number): boolean {
  return n <= 1 || toCents(amount) >= BigInt(n) * 100n;
}

/** The minimum amount in cents-string for `n` installments, e.g. `3` -> `3.00`. */
export function installmentMinimum(n: number): string {
  return fromCents(BigInt(n) * 100n);
}

/** `min(outstanding, max(0, minimumPayment - paidSinceClosing))` of the last statement. */
export function remainingMinimum(minimumPayment: string, paidSinceClosing: string, outstanding: string): string {
  const missing = toCents(minimumPayment) - toCents(paidSinceClosing);
  const positive = missing > 0n ? missing : 0n;
  const cap = toCents(outstanding);
  return fromCents(positive < cap ? positive : cap);
}
