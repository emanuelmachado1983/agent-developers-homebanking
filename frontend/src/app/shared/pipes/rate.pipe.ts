import { Pipe, PipeTransform, inject } from '@angular/core';
import { LanguageService } from '../../core/i18n/language.service';

/**
 * Annual rate (TNA, in percent) from the API string, with the format of the active language:
 * es `29,00 %`; en `29.00%`. Text formatting only: the string is never converted to a number.
 * Impure on purpose: it must update when the language changes.
 */
@Pipe({ name: 'rate', pure: false })
export class RatePipe implements PipeTransform {
  private readonly language = inject(LanguageService);

  transform(rate: string | null | undefined): string {
    if (rate == null || rate === '') {
      return '';
    }
    const match = /^(\d+)(?:\.(\d+))?$/.exec(rate);
    if (!match) {
      return rate;
    }
    const decimals = (match[2] ?? '').padEnd(2, '0');
    if (this.language.active() === 'es') {
      // Non-breaking space (U+00A0): the % sign never wraps away from the number.
      return `${match[1]},${decimals} %`;
    }
    return `${match[1]}.${decimals}%`;
  }
}
