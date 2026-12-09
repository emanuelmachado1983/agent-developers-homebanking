import { Pipe, PipeTransform } from '@angular/core';
import { Currency } from '../../core/api/models';

/**
 * Formats a money amount string with locale es-AR, per UI-GUIDELINES:
 * `$ 1.500,50` for ARS, `US$ 100,00` for USD. Never does arithmetic on the amount:
 * only parses it for display formatting (two decimals are always guaranteed by the API).
 */
@Pipe({ name: 'money' })
export class MoneyPipe implements PipeTransform {
  private readonly formatter = new Intl.NumberFormat('es-AR', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2
  });

  transform(amount: string | null | undefined, currency: Currency | null | undefined): string {
    if (amount == null || amount === '') {
      return '';
    }
    if (!/^-?\d+(\.\d+)?$/.test(amount)) {
      return amount;
    }
    // Display only. The installed TS lib types Intl.NumberFormat.format as number-only, so we keep Number().
    const formatted = this.formatter.format(Number(amount));
    const symbol = currency === 'USD' ? 'US$' : '$';
    // Non-breaking space (U+00A0): the symbol must never wrap away from the number.
    return `${symbol} ${formatted}`;
  }
}
