export interface UtcRange {
  /** Inclusive start, ISO-8601 UTC instant. */
  from: string;
  /** Exclusive end, ISO-8601 UTC instant. */
  to: string;
}

const DAY_PATTERN = /^(\d{4})-(\d{2})-(\d{2})$/;

/** Parses `YYYY-MM-DD` into a local date at midnight. Returns null when it is not a real calendar day. */
export function parseDay(day: string): Date | null {
  const match = DAY_PATTERN.exec(day);
  if (!match) {
    return null;
  }
  const [year, month, date] = [Number(match[1]), Number(match[2]), Number(match[3])];
  const parsed = new Date(year, month - 1, date);
  // new Date() rolls over invalid days (31/02): reject them.
  if (parsed.getFullYear() !== year || parsed.getMonth() !== month - 1 || parsed.getDate() !== date) {
    return null;
  }
  return parsed;
}

/** Formats a local date as `YYYY-MM-DD` (local calendar day, not UTC). */
export function formatDay(date: Date): string {
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${String(date.getFullYear()).padStart(4, '0')}-${month}-${day}`;
}

/**
 * Turns two local days (`YYYY-MM-DD`, both included) into the half-open UTC range `[from, to)` the backend takes
 * (D-006-02): `from` is 00:00 local time of the first day; `to` is 00:00 local time of the day AFTER the last day.
 * Uses the browser time zone (no zone is hard-coded) and the Date constructor for the calendar arithmetic.
 */
export function toUtcRange(fromDay: string, toDay: string): UtcRange {
  const first = parseDay(fromDay);
  const last = parseDay(toDay);
  if (!first || !last) {
    throw new Error(`Invalid day range: ${fromDay} .. ${toDay}`);
  }
  const dayAfterLast = new Date(last.getFullYear(), last.getMonth(), last.getDate() + 1);
  return { from: first.toISOString(), to: dayAfterLast.toISOString() };
}
