import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { MatSnackBar } from '@angular/material/snack-bar';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatSelectModule } from '@angular/material/select';
import { MatStepperModule } from '@angular/material/stepper';
import { AccountResponse, ProblemDetail } from '../../../../core/api/models';
import { messageForProblemDetail } from '../../../../core/errors/error-messages';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { amountFormatValidator, amountGreaterThanZeroValidator, amountMaxValidator, normalizeAmount } from '../../../../shared/validators/amount.validator';
import { ACCOUNT_TYPE_LABELS } from '../../../accounts/account-labels';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { TransfersService } from '../../services/transfers.service';

const MAX_AMOUNT = 1_000_000;

@Component({
  selector: 'app-new-transfer',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatCardModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressBarModule,
    MatProgressSpinnerModule,
    MatSelectModule,
    MatStepperModule,
    AccountNumberPipe,
    MoneyPipe
  ],
  templateUrl: './new-transfer.component.html',
  styleUrl: './new-transfer.component.scss'
})
export class NewTransferComponent {
  private readonly fb = inject(FormBuilder);
  private readonly accountsService = inject(AccountsService);
  private readonly transfersService = inject(TransfersService);
  private readonly router = inject(Router);
  private readonly snackBar = inject(MatSnackBar);
  private readonly money = new MoneyPipe();

  readonly accounts = signal<AccountResponse[]>([]);
  readonly loadingAccounts = signal(true);
  readonly loadError = signal<string | null>(null);
  readonly submitting = signal(false);
  readonly generalError = signal<string | null>(null);

  readonly form = this.fb.nonNullable.group({
    sourceAccountNumber: ['', Validators.required],
    destinationAccountNumber: ['', [Validators.required, Validators.pattern(/^\d{10}$/)]],
    amount: ['', [Validators.required, amountFormatValidator(), amountGreaterThanZeroValidator(), amountMaxValidator(MAX_AMOUNT)]],
    description: ['', [Validators.maxLength(140)]]
  });

  readonly typeLabels = ACCOUNT_TYPE_LABELS;

  // Reactive-form values are not signals: bridge them so computed() values stay in sync.
  readonly formValue = toSignal(this.form.valueChanges, { initialValue: this.form.getRawValue() });

  readonly selectedSource = computed<AccountResponse | undefined>(() => {
    const sourceNumber = this.formValue().sourceAccountNumber;
    return this.accounts().find((account) => account.accountNumber === sourceNumber);
  });

  readonly normalizedAmount = computed(() => normalizeAmount(this.formValue().amount ?? ''));

  readonly confirmLabel = computed(() => {
    const amount = this.normalizedAmount();
    const source = this.selectedSource();
    return amount && source ? `Transferir ${this.money.transform(amount, source.currency)}` : 'Transferir';
  });

  readonly amountExceedsBalance = computed(() => {
    const source = this.selectedSource();
    const amount = this.normalizedAmount();
    if (!source || !amount) {
      return false;
    }
    return Number(amount) > Number(source.balance);
  });

  constructor() {
    this.accountsService.list().subscribe({
      next: (accounts) => {
        this.accounts.set(accounts);
        this.loadingAccounts.set(false);
      },
      error: (error: HttpErrorResponse) => {
        const problem = error.error as ProblemDetail | undefined;
        this.loadError.set(messageForProblemDetail(problem));
        this.loadingAccounts.set(false);
      }
    });
  }

  isStepOneValid(): boolean {
    return this.form.controls.sourceAccountNumber.valid
      && this.form.controls.destinationAccountNumber.valid
      && this.form.controls.amount.valid
      && this.form.controls.description.valid;
  }

  confirm(): void {
    if (this.submitting()) {
      return;
    }

    const amount = this.normalizedAmount();
    if (!this.isStepOneValid() || !amount) {
      this.form.markAllAsTouched();
      this.generalError.set('Revisá los datos de la transferencia: hay campos incompletos o inválidos.');
      return;
    }

    this.generalError.set(null);
    this.submitting.set(true);

    const { sourceAccountNumber, destinationAccountNumber, description } = this.form.getRawValue();

    this.transfersService.create({
      sourceAccountNumber,
      destinationAccountNumber,
      amount,
      description: description || undefined
    }).subscribe({
      next: (response) => {
        this.submitting.set(false);
        const body = response.body;
        if (body) {
          this.snackBar.open('Transferencia enviada', 'Cerrar', { duration: 4000, politeness: 'polite' });
          this.router.navigate(['/transfers', body.id]);
        } else {
          this.generalError.set('No pudimos confirmar el envío de la transferencia. Revisá tu lista de transferencias.');
        }
      },
      error: (error: HttpErrorResponse) => {
        this.submitting.set(false);
        const problem = error.error as ProblemDetail | undefined;
        this.applyServerError(problem);
      }
    });
  }

  private applyServerError(problem: ProblemDetail | undefined): void {
    if (problem?.errors?.length) {
      for (const fieldError of problem.errors) {
        const control = this.form.get(fieldError.field);
        if (control) {
          control.setErrors({ ...control.errors, server: fieldError.message });
        }
      }
      return;
    }

    if (problem?.errorCode === 'ACCOUNT_NOT_FOUND') {
      this.form.get('sourceAccountNumber')?.setErrors({ server: messageForProblemDetail(problem) });
      return;
    }

    if (problem?.errorCode === 'DESTINATION_NOT_FOUND' || problem?.errorCode === 'SAME_ACCOUNT' || problem?.errorCode === 'CURRENCY_MISMATCH') {
      this.form.get('destinationAccountNumber')?.setErrors({ server: messageForProblemDetail(problem) });
      return;
    }

    this.generalError.set(messageForProblemDetail(problem));
  }
}
