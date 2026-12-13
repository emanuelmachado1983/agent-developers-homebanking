import { TestBed } from '@angular/core/testing';
import { provideI18nTesting } from '../../../testing/i18n-testing';
import { LanguageService } from '../../core/i18n/language.service';
import { DateTimePipe } from './date-time.pipe';

describe('DateTimePipe', () => {
  const evening = new Date(2026, 11, 12, 22, 30);

  function setup(lang: 'es' | 'en'): { pipe: DateTimePipe; language: LanguageService } {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideI18nTesting(lang)] });
    return {
      pipe: TestBed.runInInjectionContext(() => new DateTimePipe()),
      language: TestBed.inject(LanguageService)
    };
  }

  // AC-009-06
  it('es formats date and time as dd/MM/yyyy HH:mm in local time', () => {
    expect(setup('es').pipe.transform(evening)).toBe('12/12/2026 22:30');
  });

  // AC-009-06
  it('en formats date and time as "Dec 12, 2026, 10:30 PM" in local time', () => {
    expect(setup('en').pipe.transform(evening)).toBe('Dec 12, 2026, 10:30 PM');
  });

  it('formats date only in both languages', () => {
    expect(setup('es').pipe.transform(evening, 'date')).toBe('12/12/2026');
    expect(setup('en').pipe.transform(evening, 'date')).toBe('Dec 12, 2026');
  });

  it('accepts ISO strings', () => {
    const iso = evening.toISOString();
    expect(setup('es').pipe.transform(iso)).toBe('12/12/2026 22:30');
  });

  // AC-009-03
  it('follows the language when it changes', () => {
    const { pipe, language } = setup('es');
    language.set('en');
    expect(pipe.transform(evening)).toBe('Dec 12, 2026, 10:30 PM');
  });

  it('returns an empty string for empty values', () => {
    const { pipe } = setup('es');
    expect(pipe.transform(null)).toBe('');
    expect(pipe.transform(undefined)).toBe('');
  });
});
