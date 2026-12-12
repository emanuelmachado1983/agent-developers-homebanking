import { convertToParamMap } from '@angular/router';
import {
  activePreset,
  defaultPeriod,
  hasActiveFilters,
  isCanonicalUrl,
  parseFilters,
  presetPeriod,
  toQueryParams
} from './movement-filters';

const TODAY = new Date(2026, 11, 12, 15, 30); // 12/12/2026, local

function parse(params: Record<string, string | string[]>) {
  return parseFilters(convertToParamMap(params), TODAY);
}

describe('movement filters <-> URL', () => {
  // AC-007-01
  it('uses the last 30 days including today when the URL has no period', () => {
    const filters = parse({});

    expect(filters).toEqual({ account: null, period: null, types: [] });
    expect(defaultPeriod(TODAY)).toEqual({ from: '2026-11-13', to: '2026-12-12' });
    expect(hasActiveFilters(filters)).toBeFalse();
  });

  // AC-007-03
  it('reads valid params', () => {
    const filters = parse({
      account: '0000000001',
      from: '2026-12-01',
      to: '2026-12-10',
      type: ['TRANSFER_IN', 'DEPOSIT']
    });

    expect(filters.account).toBe('0000000001');
    expect(filters.period).toEqual({ from: '2026-12-01', to: '2026-12-10' });
    expect(filters.types).toEqual(['DEPOSIT', 'TRANSFER_IN']);
    expect(hasActiveFilters(filters)).toBeTrue();
  });

  // AC-007-09
  it('ignores malformed params and falls back to the default', () => {
    expect(parse({ from: 'ayer', to: '2026-12-10' }).period).toBeNull();
    expect(parse({ from: '2026-02-31', to: '2026-12-10' }).period).toBeNull();
    expect(parse({ from: '2026-12-10', to: '2026-12-01' }).period).toBeNull();
    expect(parse({ from: '2026-12-01' }).period).toBeNull();
    expect(parse({ from: '2026-12-01', to: '2026-12-13' }).period).toBeNull(); // after today
    expect(parse({ type: ['DEPOSIT', 'NOPE'] }).types).toEqual([]);
    expect(parse({ account: 'abc' }).account).toBeNull();
  });

  it('writes only what differs from the default', () => {
    expect(toQueryParams({ account: null, period: null, types: [] })).toEqual({});
    expect(
      toQueryParams({ account: '0000000001', period: { from: '2026-12-01', to: '2026-12-10' }, types: ['DEPOSIT', 'TRANSFER_IN'] })
    ).toEqual({ account: '0000000001', from: '2026-12-01', to: '2026-12-10', type: ['DEPOSIT', 'TRANSFER_IN'] });
  });

  it('knows when the URL has something to clean up', () => {
    const clean = convertToParamMap({ account: '0000000001', type: ['TRANSFER_IN', 'DEPOSIT'] });
    expect(isCanonicalUrl(clean, parseFilters(clean, TODAY))).toBeTrue();

    const dirty = convertToParamMap({ from: 'ayer', to: '2026-12-10', type: 'NOPE' });
    expect(isCanonicalUrl(dirty, parseFilters(dirty, TODAY))).toBeFalse();
  });

  // "Limpiar filtros" = writing the default filters
  it('clearing the filters gives an empty URL', () => {
    expect(toQueryParams({ account: null, period: null, types: [] })).toEqual({});
  });

  it('computes the presets', () => {
    expect(presetPeriod('last7', TODAY)).toEqual({ from: '2026-12-06', to: '2026-12-12' });
    expect(presetPeriod('last30', TODAY)).toEqual({ from: '2026-11-13', to: '2026-12-12' });
    expect(presetPeriod('thisMonth', TODAY)).toEqual({ from: '2026-12-01', to: '2026-12-12' });
    expect(presetPeriod('previousMonth', TODAY)).toEqual({ from: '2026-11-01', to: '2026-11-30' });
  });

  it('computes "Mes anterior" across a year boundary', () => {
    expect(presetPeriod('previousMonth', new Date(2026, 0, 15))).toEqual({ from: '2025-12-01', to: '2025-12-31' });
  });

  it('marks the active preset, the default being "Últimos 30 días"', () => {
    expect(activePreset({ account: null, period: null, types: [] }, TODAY)).toBe('last30');
    expect(activePreset({ account: null, period: presetPeriod('thisMonth', TODAY), types: [] }, TODAY)).toBe('thisMonth');
    expect(activePreset({ account: null, period: { from: '2026-12-02', to: '2026-12-03' }, types: [] }, TODAY)).toBeNull();
  });
});
