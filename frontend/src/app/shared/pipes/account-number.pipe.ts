import { Pipe, PipeTransform } from '@angular/core';

/** Groups a 10-digit account number for readability: "0000000001" -> "0000 000 001". */
@Pipe({ name: 'accountNumber' })
export class AccountNumberPipe implements PipeTransform {
  transform(value: string | null | undefined): string {
    if (!value) {
      return '';
    }
    const digits = value.trim();
    if (digits.length !== 10) {
      return digits;
    }
    return `${digits.slice(0, 4)} ${digits.slice(4, 7)} ${digits.slice(7)}`;
  }
}
