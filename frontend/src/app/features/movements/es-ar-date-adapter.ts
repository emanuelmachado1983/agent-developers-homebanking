import { Injectable } from '@angular/core';
import { NativeDateAdapter } from '@angular/material/core';

/**
 * Native date adapter for Argentina: typed dates are read as day/month/year (the native one reads month/day/year)
 * and weeks start on Monday. Still the Angular Material native adapter, no date library.
 */
@Injectable()
export class EsArDateAdapter extends NativeDateAdapter {
  override getFirstDayOfWeek(): number {
    return 1;
  }

  /** Zero-padded dd/mm/yyyy for the input text ("07/12/2026"); other formats (calendar labels) stay as they are. */
  override format(date: Date, displayFormat: object): string {
    const f = displayFormat as Intl.DateTimeFormatOptions;
    if (f.year === 'numeric' && f.month === 'numeric' && f.day === 'numeric' && this.isValid(date)) {
      const pad = (n: number, size = 2): string => String(n).padStart(size, '0');
      return `${pad(date.getDate())}/${pad(date.getMonth() + 1)}/${pad(date.getFullYear(), 4)}`;
    }
    return super.format(date, displayFormat);
  }

  override parse(value: unknown): Date | null {
    if (typeof value === 'string') {
      const match = /^\s*(\d{1,2})[/\-.](\d{1,2})[/\-.](\d{4})\s*$/.exec(value);
      if (!match) {
        return value.trim() === '' ? null : this.invalid();
      }
      const [day, month, year] = [Number(match[1]), Number(match[2]), Number(match[3])];
      const date = new Date(year, month - 1, day);
      return date.getFullYear() === year && date.getMonth() === month - 1 && date.getDate() === day ? date : this.invalid();
    }
    return super.parse(value);
  }
}
