import { Biller } from '../../core/api/models';
import { categoryKey, groupBillers, matchesReferencePattern } from './biller-helpers';

function biller(id: string, category: string): Biller {
  return { id, name: id, category, currency: 'ARS', referencePattern: '\\d+' };
}

describe('biller helpers', () => {
  // AC-013-02
  it('groups the catalog by category in a fixed order, keeping the API order inside, with unknown ones under "Other"', () => {
    const groups = groupBillers([biller('b', 'WATER'), biller('a', 'ELECTRICITY'), biller('c', 'WATER'), biller('z', 'SPACE')]);

    expect(groups.map((g) => g.labelKey)).toEqual(['payments.categories.ELECTRICITY', 'payments.categories.WATER', 'payments.categories.OTHER']);
    expect(groups[1].billers.map((b) => b.id)).toEqual(['b', 'c']);
    expect(groups[2].billers.map((b) => b.id)).toEqual(['z']);
  });

  it('never leaks a raw category: an unknown one maps to "Other"', () => {
    expect(categoryKey('TAXES')).toBe('payments.categories.TAXES');
    expect(categoryKey('SPACE')).toBe('payments.categories.OTHER');
    expect(categoryKey(null)).toBe('payments.categories.OTHER');
  });

  // AC-013-03
  it('matches the whole trimmed reference against the pattern', () => {
    expect(matchesReferencePattern('\\d{8,12}', '00123456')).toBeTrue();
    expect(matchesReferencePattern('\\d{8,12}', '  00123456  ')).toBeTrue();
    expect(matchesReferencePattern('\\d{8,12}', '0012345')).toBeFalse();
    expect(matchesReferencePattern('\\d{8,12}', '001234567890123')).toBeFalse();
    expect(matchesReferencePattern('\\d{8,12}', 'x00123456')).toBeFalse();
    expect(matchesReferencePattern('\\d{8}|[A-Z]{2}', 'AB1')).toBeFalse();
    expect(matchesReferencePattern('POL-\\d{7}', 'POL-1234567')).toBeTrue();
  });

  it('does not block a pattern the browser cannot compile (the backend validates again)', () => {
    expect(matchesReferencePattern('(?<bad', 'anything')).toBeTrue();
  });
});
