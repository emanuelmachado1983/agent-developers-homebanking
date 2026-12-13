import { TestBed } from '@angular/core/testing';
import { DateAdapter, provideNativeDateAdapter } from '@angular/material/core';
import { EsArDateAdapter } from './es-ar-date-adapter';

describe('EsArDateAdapter', () => {
  let adapter: EsArDateAdapter;
  const inputFormat = { year: 'numeric', month: 'numeric', day: 'numeric' };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideNativeDateAdapter(), { provide: DateAdapter, useClass: EsArDateAdapter }]
    });
    adapter = TestBed.inject(DateAdapter) as EsArDateAdapter;
  });

  it('reads typed dates as day/month/year', () => {
    expect(adapter.parse('07/12/2026')).toEqual(new Date(2026, 11, 7));
    expect(adapter.parse('1/2/2026')).toEqual(new Date(2026, 1, 1));
  });

  it('returns an invalid date for non-empty unparseable text and null for empty text', () => {
    expect(adapter.isValid(adapter.parse('abc') as Date)).toBeFalse();
    expect(adapter.isValid(adapter.parse('31/02/2026') as Date)).toBeFalse();
    expect(adapter.parse('  ')).toBeNull();
    expect(adapter.parse('')).toBeNull();
  });

  it('displays dates zero-padded as dd/mm/yyyy', () => {
    expect(adapter.format(new Date(2026, 11, 1), inputFormat)).toBe('01/12/2026');
    expect(adapter.format(new Date(2026, 0, 7), inputFormat)).toBe('07/01/2026');
  });
});
