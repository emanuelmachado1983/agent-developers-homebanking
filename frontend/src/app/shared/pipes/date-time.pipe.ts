import { formatDate, registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { Pipe, PipeTransform, inject } from '@angular/core';
import { LanguageService } from '../../core/i18n/language.service';

registerLocaleData(localeEsAr, 'es-AR');

export type DateTimeMode = 'dateTime' | 'date';

const FORMATS = {
  es: { locale: 'es-AR', dateTime: 'dd/MM/yyyy HH:mm', date: 'dd/MM/yyyy' },
  en: { locale: 'en-US', dateTime: 'MMM d, y, h:mm a', date: 'MMM d, y' }
} as const;

/**
 * Date (and time) in the user's local time, in the format of the active language:
 * es `12/12/2026 22:30`; en `Dec 12, 2026, 10:30 PM`. Impure on purpose: it must update on language change.
 */
@Pipe({ name: 'dateTime', pure: false })
export class DateTimePipe implements PipeTransform {
  private readonly language = inject(LanguageService);

  transform(value: string | number | Date | null | undefined, mode: DateTimeMode = 'dateTime'): string {
    if (value == null || value === '') {
      return '';
    }
    const format = FORMATS[this.language.active()];
    try {
      return formatDate(value, format[mode], format.locale);
    } catch {
      return String(value);
    }
  }
}
