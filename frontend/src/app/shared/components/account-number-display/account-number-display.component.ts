import { Clipboard } from '@angular/cdk/clipboard';
import { Component, inject, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';
import { AccountNumberPipe } from '../../pipes/account-number.pipe';

/** Account number shown grouped, copyable with one click (UI-GUIDELINES: Money and data). */
@Component({
  selector: 'app-account-number-display',
  standalone: true,
  imports: [AccountNumberPipe, MatIconModule, MatTooltipModule, TranslocoPipe],
  template: `
    <span class="account-number">
      <span class="account-number__value">{{ value() | accountNumber }}</span>
      <button
        type="button"
        class="account-number__copy"
        mat-icon-button
        [matTooltip]="'shared.accountNumber.copy' | transloco"
        [attr.aria-label]="'shared.accountNumber.copyAria' | transloco: { account: value() }"
        (click)="copy($event)"
      >
        <mat-icon fontSet="material-symbols-outlined">content_copy</mat-icon>
      </button>
    </span>
  `,
  styles: `
    .account-number {
      display: inline-flex;
      align-items: center;
      gap: 4px;
      font-variant-numeric: tabular-nums;
    }

    .account-number__copy {
      width: 44px;
      height: 44px;
      padding: 10px;
      border: none;
      background: transparent;
      color: var(--mat-sys-primary);
      cursor: pointer;
      border-radius: 50%;
    }

    .account-number__copy:hover {
      background: var(--mat-sys-primary-container);
    }
  `
})
export class AccountNumberDisplayComponent {
  private readonly clipboard = inject(Clipboard);
  private readonly snackBar = inject(MatSnackBar);
  private readonly transloco = inject(TranslocoService);

  readonly value = input.required<string>();

  copy(event: Event): void {
    event.stopPropagation();
    this.clipboard.copy(this.value());
    this.snackBar.open(this.transloco.translate('shared.accountNumber.copied'), this.transloco.translate('common.actions.close'), {
      duration: 2000
    });
  }
}
