import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatSelectModule } from '@angular/material/select';
import { TranslocoPipe } from '@jsverse/transloco';
import { AccountResponse, ProblemDetail } from '../../../../core/api/models';
import { keyForProblemDetail } from '../../../../core/errors/error-messages';
import { ACCOUNT_TYPE_KEYS, CURRENCY_KEYS } from '../../account-labels';
import { AccountsService } from '../../services/accounts.service';

@Component({
  selector: 'app-open-account-dialog',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatProgressSpinnerModule,
    MatSelectModule,
    TranslocoPipe
  ],
  templateUrl: './open-account-dialog.component.html',
  styleUrl: './open-account-dialog.component.scss'
})
export class OpenAccountDialogComponent {
  private readonly fb = inject(FormBuilder);
  private readonly accountsService = inject(AccountsService);
  private readonly dialogRef = inject(MatDialogRef<OpenAccountDialogComponent, AccountResponse | undefined>);

  readonly submitting = signal(false);
  /** Translation key of the error shown in the dialog. */
  readonly generalError = signal<string | null>(null);

  readonly typeOptions = Object.entries(ACCOUNT_TYPE_KEYS) as [keyof typeof ACCOUNT_TYPE_KEYS, string][];
  readonly currencyOptions = Object.entries(CURRENCY_KEYS) as [keyof typeof CURRENCY_KEYS, string][];

  readonly form = this.fb.nonNullable.group({
    type: ['CAJA_AHORRO' as const, Validators.required],
    currency: ['ARS' as const, Validators.required]
  });

  submit(): void {
    if (this.form.invalid || this.submitting()) {
      return;
    }

    this.generalError.set(null);
    this.submitting.set(true);
    this.dialogRef.disableClose = true;

    this.accountsService.open(this.form.getRawValue()).subscribe({
      next: (account) => {
        this.submitting.set(false);
        this.dialogRef.disableClose = false;
        this.dialogRef.close(account);
      },
      error: (error: HttpErrorResponse) => {
        this.submitting.set(false);
        this.dialogRef.disableClose = false;
        const problem = error.error as ProblemDetail | undefined;
        this.generalError.set(keyForProblemDetail(problem));
      }
    });
  }

  cancel(): void {
    this.dialogRef.close(undefined);
  }
}
