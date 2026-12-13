import { TestBed } from '@angular/core/testing';
import { provideI18nTesting } from '../../../testing/i18n-testing';
import { LanguageService } from '../../core/i18n/language.service';
import { MoneyPipe } from './money.pipe';

describe('MoneyPipe', () => {
  function setup(lang: 'es' | 'en'): { pipe: MoneyPipe; language: LanguageService } {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideI18nTesting(lang)] });
    return {
      pipe: TestBed.runInInjectionContext(() => new MoneyPipe()),
      language: TestBed.inject(LanguageService)
    };
  }

  describe('es', () => {
    // AC-009-06
    it('formats ARS amounts with the $ symbol and es-AR grouping', () => {
      expect(setup('es').pipe.transform('1500.50', 'ARS')).toBe('$\u00A01.500,50');
    });

    // AC-009-06
    it('formats USD amounts with the US$ symbol', () => {
      expect(setup('es').pipe.transform('100.00', 'USD')).toBe('US$\u00A0100,00');
    });

    it('always shows 2 decimals', () => {
      expect(setup('es').pipe.transform('10', 'ARS')).toBe('$\u00A010,00');
    });
  });

  describe('en', () => {
    // AC-009-06
    it('formats ARS amounts with the currency code and en-US grouping', () => {
      expect(setup('en').pipe.transform('1500.50', 'ARS')).toBe('ARS\u00A01,500.50');
    });

    // AC-009-06
    it('formats USD amounts with the currency code', () => {
      expect(setup('en').pipe.transform('100.00', 'USD')).toBe('USD\u00A0100.00');
    });

    it('always shows 2 decimals', () => {
      expect(setup('en').pipe.transform('10', 'ARS')).toBe('ARS\u00A010.00');
    });
  });

  it('uses a non-breaking space between the currency and the number', () => {
    const { pipe } = setup('es');
    expect(pipe.transform('1.00', 'ARS')).toContain('\u00A0');
    expect(pipe.transform('1.00', 'ARS')).not.toContain(' ');
  });

  // AC-009-03
  it('follows the language when it changes', () => {
    const { pipe, language } = setup('es');
    expect(pipe.transform('1500.50', 'ARS')).toBe('$\u00A01.500,50');
    language.set('en');
    expect(pipe.transform('1500.50', 'ARS')).toBe('ARS\u00A01,500.50');
  });

  it('returns an empty string for null/undefined/empty values', () => {
    const { pipe } = setup('es');
    expect(pipe.transform(null, 'ARS')).toBe('');
    expect(pipe.transform(undefined, 'ARS')).toBe('');
    expect(pipe.transform('', 'ARS')).toBe('');
  });
});
