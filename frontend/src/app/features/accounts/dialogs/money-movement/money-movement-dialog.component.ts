import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';
import { AccountResponse, LedgerEntryResponse, ProblemDetail } from '../../../../core/api/models';
import { keyForFieldError, keyForProblemDetail } from '../../../../core/errors/error-messages';
import { LanguageService } from '../../../../core/i18n/language.service';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { amountFormatValidator, amountGreaterThanZeroValidator, amountMaxValidator, normalizeAmount, revalidateOnLanguageChange } from '../../../../shared/validators/amount.validator';
import { AccountsService } from '../../services/accounts.service';

export type MoneyMovementKind = 'deposit' | 'withdrawal';

export interface MoneyMovementDialogData {
  account: AccountResponse;
  kind: MoneyMovementKind;
}

const MAX_AMOUNT = 1_000_000;

@Component({
  selector: 'app-money-movement-dialog',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatInputModule,
    MatProgressSpinnerModule,
    MoneyPipe,
    TranslocoPipe
  ],
  templateUrl: './money-movement-dialog.component.html',
  styleUrl: './money-movement-dialog.component.scss'
})
export class MoneyMovementDialogComponent {
  private readonly fb = inject(FormBuilder);
  private readonly accountsService = inject(AccountsService);
  private readonly dialogRef = inject(MatDialogRef<MoneyMovementDialogComponent, LedgerEntryResponse | undefined>);
  readonly data = inject<MoneyMovementDialogData>(MAT_DIALOG_DATA);
  private readonly language = inject(LanguageService);
  private readonly transloco = inject(TranslocoService);

  readonly submitting = signal(false);
  readonly generalError = signal<string | null>(null);

  readonly isWithdrawal = this.data.kind === 'withdrawal';
  readonly titleKey = this.isWithdrawal ? 'accounts.moneyDialog.withdrawalTitle' : 'accounts.moneyDialog.depositTitle';
  private readonly actionKey = this.isWithdrawal ? 'accounts.moneyDialog.withdrawalAction' : 'accounts.moneyDialog.depositAction';
  private readonly confirmKey = this.isWithdrawal ? 'accounts.moneyDialog.withdrawalConfirm' : 'accounts.moneyDialog.depositConfirm';

  readonly form = this.fb.nonNullable.group({
    amount: ['', [Validators.required, amountFormatValidator(() => this.language.active()), amountGreaterThanZeroValidator(() => this.language.active()), amountMaxValidator(MAX_AMOUNT, () => this.language.active())]],
    description: ['', [Validators.maxLength(140)]]
  });

  private readonly amountValue = toSignal(this.form.controls.amount.valueChanges, { initialValue: '' });
  private readonly money = new MoneyPipe();

  /** Button text with amount and currency, e.g. "Retirar $ 1.500,00" / "Withdraw ARS 1,500.00" (UI-GUIDELINES). */
  readonly confirmLabel = computed(() => {
    const lang = this.language.active();
    const amount = normalizeAmount(this.amountValue(), lang);
    return amount
      ? this.transloco.translate(this.confirmKey, { amount: this.money.transform(amount, this.data.account.currency) })
      : this.transloco.translate(this.actionKey);
  });

  constructor() {
    revalidateOnLanguageChange(() => this.language.active(), this.form.controls.amount);
  }

  get insufficientWarning(): boolean {
    if (!this.isWithdrawal) {
      return false;
    }
    const normalized = normalizeAmount(this.form.controls.amount.value, this.language.active());
    if (!normalized) {
      return false;
    }
    return Number(normalized) > Number(this.data.account.balance);
  }

  submit(): void {
    if (this.form.invalid || this.submitting()) {
      this.form.markAllAsTouched();
      return;
    }

    const normalizedAmount = normalizeAmount(this.form.controls.amount.value, this.language.active());
    if (!normalizedAmount) {
      return;
    }

    this.generalError.set(null);
    this.submitting.set(true);
    this.dialogRef.disableClose = true;

    const request = {
      amount: normalizedAmount,
      description: this.form.controls.description.value || undefined
    };

    const accountNumber = this.data.account.accountNumber;
    const call = this.isWithdrawal
      ? this.accountsService.withdraw(accountNumber, request)
      : this.accountsService.deposit(accountNumber, request);

    call.subscribe({
      next: (entry) => {
        this.submitting.set(false);
        this.dialogRef.disableClose = false;
        this.dialogRef.close(entry);
      },
      error: (error: HttpErrorResponse) => {
        this.submitting.set(false);
        this.dialogRef.disableClose = false;
        const problem = error.error as ProblemDetail | undefined;
        if (problem?.errors?.length) {
          let mapped = false;
          for (const fieldError of problem.errors) {
            const control = this.form.get(fieldError.field);
            if (control) {
              control.setErrors({ ...control.errors, server: keyForFieldError(fieldError.field) });
              control.markAsTouched();
              mapped = true;
            }
          }
          if (mapped) {
            return;
          }
        }
        this.generalError.set(keyForProblemDetail(problem));
      }
    });
  }

  cancel(): void {
    this.dialogRef.close(undefined);
  }
}
