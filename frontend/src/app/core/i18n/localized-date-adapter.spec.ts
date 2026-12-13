import { TestBed } from '@angular/core/testing';
import { DateAdapter } from '@angular/material/core';
import { provideI18nTesting } from '../../../testing/i18n-testing';
import { LanguageService } from './language.service';
import { LocalizedDateAdapter } from './localized-date-adapter';

describe('LocalizedDateAdapter', () => {
  const inputFormat = { year: 'numeric', month: 'numeric', day: 'numeric' };

  function setup(lang: 'es' | 'en'): { adapter: LocalizedDateAdapter; language: LanguageService } {
    TestBed.configureTestingModule({
      providers: [provideI18nTesting(lang), { provide: DateAdapter, useClass: LocalizedDateAdapter }]
    });
    return { adapter: TestBed.inject(DateAdapter) as LocalizedDateAdapter, language: TestBed.inject(LanguageService) };
  }

  describe('es', () => {
    it('reads typed dates as day/month/year', () => {
      const { adapter } = setup('es');
      expect(adapter.parse('07/12/2026')).toEqual(new Date(2026, 11, 7));
      expect(adapter.parse('1/2/2026')).toEqual(new Date(2026, 1, 1));
    });

    it('returns an invalid date for non-empty unparseable text and null for empty text', () => {
      const { adapter } = setup('es');
      expect(adapter.isValid(adapter.parse('abc') as Date)).toBeFalse();
      expect(adapter.isValid(adapter.parse('31/02/2026') as Date)).toBeFalse();
      expect(adapter.parse('  ')).toBeNull();
      expect(adapter.parse('')).toBeNull();
    });

    it('displays dates zero-padded as dd/mm/yyyy and starts the week on Monday', () => {
      const { adapter } = setup('es');
      expect(adapter.format(new Date(2026, 11, 1), inputFormat)).toBe('01/12/2026');
      expect(adapter.format(new Date(2026, 0, 7), inputFormat)).toBe('07/01/2026');
      expect(adapter.getFirstDayOfWeek()).toBe(1);
    });
  });

  describe('en', () => {
    // AC-009-03
    it('reads typed dates as month/day/year', () => {
      const { adapter } = setup('en');
      expect(adapter.parse('12/07/2026')).toEqual(new Date(2026, 11, 7));
      expect(adapter.isValid(adapter.parse('31/02/2026') as Date)).toBeFalse();
    });

    it('displays dates as mm/dd/yyyy and starts the week on Sunday', () => {
      const { adapter } = setup('en');
      expect(adapter.format(new Date(2026, 11, 1), inputFormat)).toBe('12/01/2026');
      expect(adapter.getFirstDayOfWeek()).toBe(0);
    });
  });

  it('follows the language when it changes', () => {
    const { adapter, language } = setup('es');
    language.set('en');
    expect(adapter.format(new Date(2026, 11, 1), inputFormat)).toBe('12/01/2026');
  });
});
