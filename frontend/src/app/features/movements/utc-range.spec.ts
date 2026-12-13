import { formatDay, parseDay, toUtcRange } from './utc-range';

// The browser zone is used (nothing hard-coded), so expectations are built from local-time constructors.
describe('toUtcRange', () => {
  // AC-007-04
  it('starts at local midnight of the first day and ends at local midnight of the day after the last day', () => {
    const range = toUtcRange('2026-12-01', '2026-12-12');

    expect(range.from).toBe(new Date(2026, 11, 1, 0, 0, 0, 0).toISOString());
    expect(range.to).toBe(new Date(2026, 11, 13, 0, 0, 0, 0).toISOString());
  });

  it('includes the whole last day: the end is exclusive and 24 hours after its start', () => {
    const range = toUtcRange('2026-12-12', '2026-12-12');

    expect(new Date(range.to).getTime() - new Date(range.from).getTime()).toBe(24 * 60 * 60 * 1000);
    expect(range.from).toBe(new Date(2026, 11, 12).toISOString());
  });

  it('crosses month boundaries', () => {
    const range = toUtcRange('2026-01-31', '2026-02-28');

    expect(range.from).toBe(new Date(2026, 0, 31).toISOString());
    expect(range.to).toBe(new Date(2026, 2, 1).toISOString());
  });

  it('crosses year boundaries', () => {
    const range = toUtcRange('2026-12-31', '2026-12-31');

    expect(range.from).toBe(new Date(2026, 11, 31).toISOString());
    expect(range.to).toBe(new Date(2027, 0, 1).toISOString());
  });

  it('handles the 29th of February of a leap year', () => {
    expect(toUtcRange('2028-02-29', '2028-02-29').to).toBe(new Date(2028, 2, 1).toISOString());
  });

  it('returns ISO-8601 UTC instants with milliseconds', () => {
    const range = toUtcRange('2026-12-01', '2026-12-12');

    expect(range.from).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/);
    expect(range.to).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/);
  });

  it('rejects days that are not real calendar days', () => {
    expect(() => toUtcRange('2026-02-30', '2026-03-01')).toThrow();
    expect(() => toUtcRange('hoy', '2026-03-01')).toThrow();
  });
});

describe('parseDay / formatDay', () => {
  it('round-trips a local day', () => {
    expect(formatDay(parseDay('2026-03-09')!)).toBe('2026-03-09');
  });

  it('rejects malformed days', () => {
    expect(parseDay('2026-13-01')).toBeNull();
    expect(parseDay('2026-1-1')).toBeNull();
    expect(parseDay('')).toBeNull();
  });
});
