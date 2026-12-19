import { lastStatement } from '../../../testing/card-fixtures';
import { INSTALLMENT_OPTIONS, categoryIcon, categoryKey, hasOutstanding, statementState } from './card-helpers';

describe('card-helpers', () => {
  // AC-017-04
  it('offers 1, 3, 6 and 12 installments', () => {
    expect(INSTALLMENT_OPTIONS).toEqual([1, 3, 6, 12]);
  });

  it('maps categories to a label key and an icon, with a generic fallback', () => {
    expect(categoryKey('FUEL')).toBe('cards.category.FUEL');
    expect(categoryIcon('FUEL')).toBe('local_gas_station');
    expect(categoryKey('SOMETHING_NEW')).toBe('cards.category.default');
    expect(categoryIcon(null)).toBe('storefront');
  });

  // AC-017-03
  it('derives the state chip of the last statement', () => {
    const now = new Date('2026-12-15T00:00:00Z');
    expect(statementState(lastStatement({ outstanding: '0.00' }), now)).toBe('PAID');
    expect(statementState(lastStatement({ outstanding: '100.00', minimumCovered: true, dueAt: '2026-12-01T00:00:00Z' }), now)).toBe('MINIMUM_COVERED');
    expect(statementState(lastStatement({ dueAt: '2026-12-01T00:00:00Z' }), now)).toBe('OVERDUE');
    expect(statementState(lastStatement({ dueAt: '2026-12-20T00:00:00Z' }), now)).toBe('DUE');
  });

  it('tells if there is something left to pay', () => {
    expect(hasOutstanding({ lastStatement: null })).toBeFalse();
    expect(hasOutstanding({ lastStatement: lastStatement({ outstanding: '0.00' }) })).toBeFalse();
    expect(hasOutstanding({ lastStatement: lastStatement() })).toBeTrue();
  });
});
