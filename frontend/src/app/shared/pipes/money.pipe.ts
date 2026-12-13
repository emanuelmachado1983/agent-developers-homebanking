import { Pipe, PipeTransform, inject } from '@angular/core';
import { Currency } from '../../core/api/models';
import { Language, LanguageService } from '../../core/i18n/language.service';

const NUMBER_FORMATS: Record<Language, Intl.NumberFormat> = {
  es: new Intl.NumberFormat('es-AR', { minimumFractionDigits: 2, maximumFractionDigits: 2 }),
  en: new Intl.NumberFormat('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
};

/**
 * Formats a money amount string with the format of the active language (UI-GUIDELINES: Money and data):
 * es `$ 1.500,50` / `US$ 100,00`; en `ARS 1,500.50` / `USD 100.00`. Never does arithmetic on the amount:
 * only parses it for display formatting (two decimals are always guaranteed by the API).
 * Impure on purpose: it must update when the language changes.
 */
@Pipe({ name: 'money', pure: false })
export class MoneyPipe implements PipeTransform {
  private readonly language = inject(LanguageService);

  transform(amount: string | null | undefined, currency: Currency | null | undefined): string {
    if (amount == null || amount === '') {
      return '';
    }
    if (!/^-?\d+(\.\d+)?$/.test(amount)) {
      return amount;
    }
    const lang = this.language.active();
    // Display only. The installed TS lib types Intl.NumberFormat.format as number-only, so we keep Number().
    const formatted = NUMBER_FORMATS[lang].format(Number(amount));
    const symbol = lang === 'es' ? (currency === 'USD' ? 'US$' : '$') : (currency === 'USD' ? 'USD' : 'ARS');
    // Non-breaking space (U+00A0): the symbol must never wrap away from the number.
    return `${symbol}\u00A0${formatted}`;
  }
}
