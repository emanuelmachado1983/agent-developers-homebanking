import { TestBed } from '@angular/core/testing';
import { LanguageService } from '../../core/i18n/language.service';
import { provideI18nTesting } from '../../../testing/i18n-testing';
import { RatePipe } from './rate.pipe';

describe('RatePipe', () => {
  function pipe(lang: 'es' | 'en'): RatePipe {
    TestBed.configureTestingModule({ providers: [provideI18nTesting(lang)] });
    return TestBed.runInInjectionContext(() => new RatePipe());
  }

  // AC-011-09
  it('formats the API string with the decimal separator of the language (es: "29,00 %")', () => {
    const rate = pipe('es');
    expect(rate.transform('29.00')).toBe('29,00 %');
    expect(rate.transform('0.50')).toBe('0,50 %');
  });

  // AC-011-09
  it('formats the API string with the decimal separator of the language (en: "29.00%")', () => {
    const rate = pipe('en');
    expect(rate.transform('29.00')).toBe('29.00%');
    expect(rate.transform('100.00')).toBe('100.00%');
  });

  it('follows a language change', () => {
    const rate = pipe('es');
    expect(rate.transform('1.50')).toBe('1,50 %');
    TestBed.inject(LanguageService).set('en');
    expect(rate.transform('1.50')).toBe('1.50%');
  });

  it('pads missing decimals, keeps what it does not understand and returns empty for no value', () => {
    const rate = pipe('en');
    expect(rate.transform('29')).toBe('29.00%');
    expect(rate.transform('abc')).toBe('abc');
    expect(rate.transform(null)).toBe('');
    expect(rate.transform('')).toBe('');
  });
});
