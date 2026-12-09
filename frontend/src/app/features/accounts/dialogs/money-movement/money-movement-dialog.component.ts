import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { AccountResponse, LedgerEntryResponse, ProblemDetail } from '../../../../core/api/models';
import { messageForFieldError, messageForProblemDetail } from '../../../../core/errors/error-messages';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { amountFormatValidator, amountGreaterThanZeroValidator, amountMaxValidator, normalizeAmount } from '../../../../shared/validators/amount.validator';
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
    MoneyPipe
  ],
  templateUrl: './money-movement-dialog.component.html',
  styleUrl: './money-movement-dialog.component.scss'
})
export class MoneyMovementDialogComponent {
  private readonly fb = inject(FormBuilder);
  private readonly accountsService = inject(AccountsService);
  private readonly dialogRef = inject(MatDialogRef<MoneyMovementDialogComponent, LedgerEntryResponse | undefined>);
  readonly data = inject<MoneyMovementDialogData>(MAT_DIALOG_DATA);

  readonly submitting = signal(false);
  readonly generalError = signal<string | null>(null);

  readonly isWithdrawal = this.data.kind === 'withdrawal';
  readonly title = this.isWithdrawal ? 'Retirar dinero' : 'Depositar dinero';
  readonly actionLabel = this.isWithdrawal ? 'Retirar' : 'Depositar';

  readonly form = this.fb.nonNullable.group({
    amount: ['', [Validators.required, amountFormatValidator(), amountGreaterThanZeroValidator(), amountMaxValidator(MAX_AMOUNT)]],
    description: ['', [Validators.maxLength(140)]]
  });

  private readonly amountValue = toSignal(this.form.controls.amount.valueChanges, { initialValue: '' });
  private readonly money = new MoneyPipe();

  /** Button text with amount and currency, e.g. "Retirar $ 1.500,00" (UI-GUIDELINES). */
  readonly confirmLabel = computed(() => {
    const amount = normalizeAmount(this.amountValue());
    return amount ? `${this.actionLabel} ${this.money.transform(amount, this.data.account.currency)}` : this.actionLabel;
  });

  get insufficientWarning(): boolean {
    if (!this.isWithdrawal) {
      return false;
    }
    const normalized = normalizeAmount(this.form.controls.amount.value);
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

    const normalizedAmount = normalizeAmount(this.form.controls.amount.value);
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
              control.setErrors({ ...control.errors, server: messageForFieldError(fieldError.field) });
              control.markAsTouched();
              mapped = true;
            }
          }
          if (mapped) {
            return;
          }
        }
        this.generalError.set(messageForProblemDetail(problem));
      }
    });
  }

  cancel(): void {
    this.dialogRef.close(undefined);
  }
}
