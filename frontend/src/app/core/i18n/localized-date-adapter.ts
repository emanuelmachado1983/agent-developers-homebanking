import { Injectable, effect, inject } from '@angular/core';
import { NativeDateAdapter } from '@angular/material/core';
import { Language, LanguageService } from './language.service';

const LOCALES: Record<Language, string> = { es: 'es-AR', en: 'en-US' };

/**
 * Native date adapter that follows the active language (no date library).
 * `es`: dd/mm/yyyy, weeks start on Monday. `en`: mm/dd/yyyy (en-US), weeks start on Sunday.
 */
@Injectable()
export class LocalizedDateAdapter extends NativeDateAdapter {
  private readonly language = inject(LanguageService);

  constructor() {
    super();
    this.setLocale(LOCALES[this.language.active()]);
    effect(() => this.setLocale(LOCALES[this.language.active()]));
  }

  override getFirstDayOfWeek(): number {
    return this.language.active() === 'es' ? 1 : 0;
  }

  /** Zero-padded day/month/year (es) or month/day/year (en) for the input text; other formats (calendar labels) stay. */
  override format(date: Date, displayFormat: object): string {
    const f = displayFormat as Intl.DateTimeFormatOptions;
    if (f.year === 'numeric' && f.month === 'numeric' && f.day === 'numeric' && this.isValid(date)) {
      const pad = (n: number, size = 2): string => String(n).padStart(size, '0');
      const day = pad(date.getDate());
      const month = pad(date.getMonth() + 1);
      const year = pad(date.getFullYear(), 4);
      return this.language.active() === 'es' ? `${day}/${month}/${year}` : `${month}/${day}/${year}`;
    }
    return super.format(date, displayFormat);
  }

  override parse(value: unknown): Date | null {
    if (typeof value === 'string') {
      const match = /^\s*(\d{1,2})[/\-.](\d{1,2})[/\-.](\d{4})\s*$/.exec(value);
      if (!match) {
        return value.trim() === '' ? null : this.invalid();
      }
      const first = Number(match[1]);
      const second = Number(match[2]);
      const [day, month] = this.language.active() === 'es' ? [first, second] : [second, first];
      const year = Number(match[3]);
      const date = new Date(year, month - 1, day);
      return date.getFullYear() === year && date.getMonth() === month - 1 && date.getDate() === day ? date : this.invalid();
    }
    return super.parse(value);
  }
}
