import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, ElementRef, Injector, afterNextRender, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, ValidatorFn, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatSelect, MatSelectModule } from '@angular/material/select';
import { MatSnackBar } from '@angular/material/snack-bar';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';
import { forkJoin } from 'rxjs';
import { AccountResponse, Biller, ProblemDetail } from '../../../../core/api/models';
import { isAmbiguousFailure, keyForFieldError, keyForProblemDetail } from '../../../../core/errors/error-messages';
import { LanguageService } from '../../../../core/i18n/language.service';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../../shared/components/error-state/error-state.component';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import {
  amountFormatValidator,
  amountGreaterThanZeroValidator,
  amountMaxValidator,
  normalizeAmount,
  revalidateOnLanguageChange
} from '../../../../shared/validators/amount.validator';
import { ACCOUNT_TYPE_KEYS } from '../../../accounts/account-labels';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { isAmountGreater } from '../../../../shared/validators/amount-compare';
import { categoryKey, groupBillers, matchesReferencePattern } from '../../biller-helpers';
import { PaymentsService } from '../../services/payments.service';

const MAX_AMOUNT = 1_000_000;
const MAX_REFERENCE_LENGTH = 30;

/** Translation key of the message shown when the POST outcome is unknown (network error, 503, 504). */
export const AMBIGUOUS_SUBMIT_KEY = 'payments.confirm.ambiguousSubmit';

type Step = 'form' | 'confirm';
type FieldName = 'billerId' | 'accountNumber' | 'customerReference' | 'amount';
type LoadState = 'loading' | 'ready' | 'noAccounts' | 'error';

/** POST errors that belong to one field. */
const ERROR_FIELDS: Record<string, FieldName> = {
  INVALID_CUSTOMER_REFERENCE: 'customerReference',
  CURRENCY_MISMATCH: 'accountNumber',
  ACCOUNT_NOT_FOUND: 'accountNumber',
  BILLER_NOT_FOUND: 'billerId'
};

/** Messages that differ from the generic `errors.<CODE>` text because of the context of this form. */
const ERROR_KEY_OVERRIDES: Record<string, string> = {
  CURRENCY_MISMATCH: 'payments.form.account.currencyMismatch'
};

const FIELD_NAMES: readonly string[] = ['billerId', 'accountNumber', 'customerReference', 'amount'];

@Component({
  selector: 'app-new-payment',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressBarModule,
    MatProgressSpinnerModule,
    MatSelectModule,
    AccountNumberPipe,
    MoneyPipe,
    TranslocoPipe,
    EmptyStateComponent,
    ErrorStateComponent
  ],
  templateUrl: './new-payment.component.html',
  styleUrl: './new-payment.component.scss'
})
export class NewPaymentComponent {
  private readonly fb = inject(FormBuilder);
  private readonly accountsService = inject(AccountsService);
  private readonly payments = inject(PaymentsService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly snackBar = inject(MatSnackBar);
  private readonly injector = inject(Injector);
  private readonly language = inject(LanguageService);
  private readonly transloco = inject(TranslocoService);

  readonly typeKeys = ACCOUNT_TYPE_KEYS;
  readonly categoryKey = categoryKey;

  readonly accounts = signal<AccountResponse[]>([]);
  readonly billers = signal<Biller[]>([]);
  readonly loadState = signal<LoadState>('loading');
  /** Translation key of the load error. */
  readonly loadError = signal<string | null>(null);

  readonly step = signal<Step>('form');
  readonly submitting = signal(false);
  /** Set once the POST was accepted: the button stays disabled until navigation (no second POST). */
  private submitted = false;
  /** True when the outcome of the POST is unknown, so the user is pointed to the list. */
  readonly ambiguousSubmit = signal(false);
  /** Translation key of an error of the POST that doesn't belong to a field (shown in the confirmation). */
  readonly submitError = signal<string | null>(null);
  /** Why the user was sent back to the form (translation key; role="alert"). */
  readonly returnReason = signal<string | null>(null);

  /**
   * Messages (translation keys) a rejected POST attached to a field. Kept outside the controls and read by a validator:
   * Angular re-runs the validators when a field is rendered again (going back to the form), which would erase errors
   * set by hand.
   */
  private readonly fieldErrors = signal<Partial<Record<FieldName, string>>>({});

  readonly form = this.fb.group({
    billerId: this.fb.nonNullable.control('', [Validators.required, this.serverErrorValidator('billerId')]),
    accountNumber: this.fb.nonNullable.control('', [Validators.required, this.serverErrorValidator('accountNumber')]),
    customerReference: this.fb.nonNullable.control('', [
      this.serverErrorValidator('customerReference'),
      this.referenceValidator()
    ]),
    amount: this.fb.nonNullable.control('', [
      this.serverErrorValidator('amount'),
      Validators.required,
      amountFormatValidator(() => this.language.active()),
      amountGreaterThanZeroValidator(() => this.language.active()),
      amountMaxValidator(MAX_AMOUNT, () => this.language.active())
    ])
  });

  // Reactive-form values are not signals: bridge them so computed() values stay in sync.
  readonly formValue = toSignal(this.form.valueChanges, { initialValue: this.form.getRawValue() });

  /** The catalog grouped by category (translated in the template). */
  readonly billerGroups = computed(() => groupBillers(this.billers()));

  readonly selectedBiller = computed<Biller | undefined>(() =>
    this.billers().find((biller) => biller.id === this.formValue().billerId)
  );

  /** Accounts in the biller's currency; all of them while no biller is chosen. */
  readonly eligibleAccounts = computed<AccountResponse[]>(() => {
    const biller = this.selectedBiller();
    return biller ? this.accounts().filter((account) => account.currency === biller.currency) : this.accounts();
  });

  /** The chosen biller accepts a currency in which the user has no account. */
  readonly noAccountForBiller = computed(() => !!this.selectedBiller() && this.eligibleAccounts().length === 0);

  readonly selectedAccount = computed<AccountResponse | undefined>(() =>
    this.accounts().find((account) => account.accountNumber === this.formValue().accountNumber)
  );

  readonly normalizedAmount = computed(() => normalizeAmount(this.formValue().amount ?? '', this.language.active()));

  /** The amount is above the selected account's balance: a warning in the confirmation, never a block. */
  readonly amountExceedsBalance = computed(() => {
    const account = this.selectedAccount();
    const amount = this.normalizedAmount();
    return !!account && !!amount && isAmountGreater(amount, account.balance);
  });

  /** The reference as it is sent: trimmed. */
  readonly trimmedReference = computed(() => (this.formValue().customerReference ?? '').trim());

  /** Bumped when the validity changes without a value change (a server error flagged on a field). */
  private readonly validityTick = signal(0);

  readonly canContinue = computed(() => {
    this.validityTick();
    this.formValue();
    return this.form.valid && !!this.selectedBiller() && !!this.selectedAccount() && !!this.normalizedAmount();
  });

  private readonly billerSelect = viewChild<MatSelect>('billerSelect');
  private readonly accountSelect = viewChild<MatSelect>('accountSelect');
  private readonly referenceInput = viewChild<ElementRef<HTMLInputElement>>('referenceInput');
  private readonly amountInput = viewChild<ElementRef<HTMLInputElement>>('amountInput');
  private readonly confirmHeading = viewChild<ElementRef<HTMLElement>>('confirmHeading');

  constructor() {
    revalidateOnLanguageChange(() => this.language.active(), this.form.controls.amount);

    this.form.controls.billerId.valueChanges.pipe(takeUntilDestroyed(inject(DestroyRef))).subscribe(() => this.onBillerChanged());
    this.form.valueChanges.pipe(takeUntilDestroyed(inject(DestroyRef))).subscribe(() => this.onInputsChanged());

    this.load();
  }

  load(): void {
    this.loadState.set('loading');
    forkJoin({ accounts: this.accountsService.list(), billers: this.payments.billers() }).subscribe({
      next: ({ accounts, billers }) => {
        this.accounts.set(accounts);
        this.billers.set(billers);
        if (accounts.length === 0) {
          this.loadState.set('noAccounts');
          return;
        }
        this.loadState.set('ready');
        this.preselect(accounts, billers);
      },
      error: (error: HttpErrorResponse) => {
        this.loadError.set(keyForProblemDetail(error.error as ProblemDetail | undefined));
        this.loadState.set('error');
      }
    });
  }

  /** `?biller=<id>` and `?account=<number>` preselect values when they are valid (and the account fits the biller). */
  private preselect(accounts: AccountResponse[], billers: Biller[]): void {
    const params = this.route.snapshot.queryParamMap;
    const biller = billers.find((b) => b.id === params.get('biller'));
    if (biller) {
      this.form.controls.billerId.setValue(biller.id);
    }
    const account = accounts.find((a) => a.accountNumber === params.get('account'));
    if (account && (!biller || biller.currency === account.currency)) {
      this.form.controls.accountNumber.setValue(account.accountNumber);
    }
  }

  /** A biller in another currency makes the chosen account invalid: clear it. The reference pattern changes too. */
  private onBillerChanged(): void {
    // Read the controls, not formValue(): that signal is updated after this control-level emission.
    const biller = this.billers().find((b) => b.id === this.form.controls.billerId.value);
    const account = this.form.controls.accountNumber.value;
    const eligible = biller ? this.accounts().filter((a) => a.currency === biller.currency) : this.accounts();
    if (account && !eligible.some((a) => a.accountNumber === account)) {
      this.form.controls.accountNumber.setValue('');
    }
    this.form.controls.customerReference.updateValueAndValidity({ emitEvent: false });
  }

  private onInputsChanged(): void {
    // Errors of a rejected POST belong to the old inputs: validators run again and clear them.
    this.fieldErrors.set({});
    for (const control of Object.values(this.form.controls)) {
      control.updateValueAndValidity({ emitEvent: false });
    }
    this.returnReason.set(null);
    this.submitError.set(null);
    this.validityTick.update((n) => n + 1);
  }

  /** Whole-match against the biller's pattern from the API, on the trimmed text; 1 to 30 characters. */
  private referenceValidator(): ValidatorFn {
    return (control: AbstractControl): ValidationErrors | null => {
      const reference = String(control.value ?? '').trim();
      if (reference.length === 0) {
        return { required: true };
      }
      if (reference.length > MAX_REFERENCE_LENGTH) {
        return { tooLong: true };
      }
      const biller = this.billers().find((b) => b.id === this.form?.controls.billerId.value);
      return biller && !matchesReferencePattern(biller.referencePattern, reference) ? { referencePattern: true } : null;
    };
  }

  private serverErrorValidator(field: FieldName): ValidatorFn {
    return () => {
      const key = this.fieldErrors()[field];
      return key ? { server: key } : null;
    };
  }

  /** Shows `key` as the error of the field (next to it) until the user edits something. */
  private flagField(field: FieldName, key: string): void {
    const control: AbstractControl = this.form.controls[field];
    this.fieldErrors.update((errors) => ({ ...errors, [field]: key }));
    control.updateValueAndValidity({ emitEvent: false });
    control.markAsTouched();
    this.validityTick.update((n) => n + 1);
  }

  // ---------- Steps ----------

  goToConfirmation(): void {
    if (!this.canContinue()) {
      this.form.markAllAsTouched();
      return;
    }
    this.step.set('confirm');
    afterNextRender(() => this.confirmHeading()?.nativeElement.focus(), { injector: this.injector });
  }

  backToForm(): void {
    if (this.submitting()) {
      return;
    }
    this.step.set('form');
  }

  confirm(): void {
    if (this.submitting() || this.submitted) {
      return;
    }
    const amount = this.normalizedAmount();
    if (!this.canContinue() || !amount) {
      this.step.set('form');
      return;
    }

    this.submitError.set(null);
    this.ambiguousSubmit.set(false);
    this.submitting.set(true);

    const raw = this.form.getRawValue();
    this.payments
      .create({ accountNumber: raw.accountNumber, billerId: raw.billerId, customerReference: raw.customerReference.trim(), amount })
      .subscribe({
        next: (response) => {
          const body = response.body;
          if (body) {
            // Stay disabled: the detail screen is a lazy chunk and a second POST would debit the account twice.
            this.submitted = true;
            this.snackBar.open(this.transloco.translate('payments.confirm.sent'), this.transloco.translate('common.actions.close'), {
              duration: 4000,
              politeness: 'polite'
            });
            this.router.navigate(['/payments', body.id]);
          } else {
            this.submitting.set(false);
            this.ambiguousSubmit.set(true);
            this.submitError.set(AMBIGUOUS_SUBMIT_KEY);
          }
        },
        error: (error: HttpErrorResponse) => {
          this.submitting.set(false);
          if (isAmbiguousFailure(error.status)) {
            this.ambiguousSubmit.set(true);
            this.submitError.set(AMBIGUOUS_SUBMIT_KEY);
            return;
          }
          this.applyServerError(error.error as ProblemDetail | undefined);
        }
      });
  }

  private applyServerError(problem: ProblemDetail | undefined): void {
    const code = problem?.errorCode ?? '';
    const message = ERROR_KEY_OVERRIDES[code] ?? keyForProblemDetail(problem);
    let target: FieldName | null = null;

    if (problem?.errors?.length) {
      for (const fieldError of problem.errors) {
        if (FIELD_NAMES.includes(fieldError.field)) {
          const field = fieldError.field as FieldName;
          this.flagField(field, keyForFieldError(field));
          target ??= field;
        }
      }
    }
    const byCode = ERROR_FIELDS[code];
    if (!target && byCode) {
      target = byCode;
      this.flagField(byCode, message);
    }

    if (!target) {
      // Not about a field: stay on the confirmation and let the user try again.
      this.submitError.set(message);
      return;
    }
    this.returnReason.set(message);
    this.step.set('form');
    this.focusField(target);
  }

  private focusField(field: FieldName): void {
    afterNextRender(
      () => {
        switch (field) {
          case 'billerId':
            this.billerSelect()?.focus();
            break;
          case 'accountNumber':
            this.accountSelect()?.focus();
            break;
          case 'customerReference':
            this.referenceInput()?.nativeElement.focus();
            break;
          case 'amount':
            this.amountInput()?.nativeElement.focus();
            break;
        }
      },
      { injector: this.injector }
    );
  }

  /** Server-side message key of a field control, if any. */
  serverError(field: FieldName): string | null {
    const error = this.form.controls[field].errors?.['server'];
    return typeof error === 'string' ? error : null;
  }
}
