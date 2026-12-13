import { TestBed } from '@angular/core/testing';
import { provideI18nTesting } from '../../../testing/i18n-testing';
import { LanguageService } from './language.service';
import { TranslatedDatepickerIntl, TranslatedPaginatorIntl, TranslatedStepperIntl, TransfersPaginatorIntl } from './material-intl';

describe('Material intl', () => {
  function setup(lang: 'es' | 'en'): LanguageService {
    TestBed.configureTestingModule({
      providers: [provideI18nTesting(lang), TranslatedPaginatorIntl, TransfersPaginatorIntl, TranslatedStepperIntl, TranslatedDatepickerIntl]
    });
    return TestBed.inject(LanguageService);
  }

  it('es: translates the paginator, stepper and date picker', () => {
    setup('es');
    const paginator = TestBed.inject(TranslatedPaginatorIntl);
    expect(paginator.getRangeLabel(0, 20, 1)).toBe('1 – 1 de 1');
    expect(paginator.getRangeLabel(0, 20, 0)).toBe('0 de 0');
    expect(paginator.itemsPerPageLabel).toBe('Movimientos por página:');
    expect(TestBed.inject(TransfersPaginatorIntl).itemsPerPageLabel).toBe('Transferencias por página:');
    expect(TestBed.inject(TranslatedStepperIntl).optionalLabel).toBe('Opcional');
    expect(TestBed.inject(TranslatedDatepickerIntl).nextMonthLabel).toBe('Mes siguiente');
  });

  it('en: translates the paginator, stepper and date picker', () => {
    setup('en');
    const paginator = TestBed.inject(TranslatedPaginatorIntl);
    expect(paginator.getRangeLabel(1, 20, 45)).toBe('21 – 40 of 45');
    expect(paginator.nextPageLabel).toBe('Next page');
    expect(TestBed.inject(TransfersPaginatorIntl).itemsPerPageLabel).toBe('Transfers per page:');
    expect(TestBed.inject(TranslatedStepperIntl).completedLabel).toBe('Completed');
    expect(TestBed.inject(TranslatedDatepickerIntl).nextMonthLabel).toBe('Next month');
  });

  // AC-009-03
  it('follows the language when it changes', () => {
    const language = setup('es');
    const paginator = TestBed.inject(TranslatedPaginatorIntl);
    const datepicker = TestBed.inject(TranslatedDatepickerIntl);
    let notified = 0;
    paginator.changes.subscribe(() => notified++);

    language.set('en');

    expect(paginator.itemsPerPageLabel).toBe('Movements per page:');
    expect(datepicker.prevMonthLabel).toBe('Previous month');
    expect(notified).toBeGreaterThan(0);
  });
});
