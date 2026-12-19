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
import { MatRadioModule } from '@angular/material/radio';
import { MatSelect, MatSelectModule } from '@angular/material/select';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslocoPipe } from '@jsverse/transloco';
import { forkJoin, switchMap } from 'rxjs';
import { AccountResponse, CardPaymentResponse, CardResponse, ProblemDetail } from '../../../../core/api/models';
import { isAmbiguousFailure, keyForFieldError, keyForProblemDetail } from '../../../../core/errors/error-messages';
import { LanguageService } from '../../../../core/i18n/language.service';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../../shared/components/error-state/error-state.component';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { DateTimePipe } from '../../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import {
  amountFormatValidator,
  amountGreaterThanZeroValidator,
  normalizeAmount,
  revalidateOnLanguageChange
} from '../../../../shared/validators/amount.validator';
import { ACCOUNT_TYPE_KEYS } from '../../../accounts/account-labels';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { hasOutstanding } from '../../card-helpers';
import { compareAmounts, isPositive, remainingMinimum } from '../../card-money';
import { CardBlockedBannerComponent } from '../../components/blocked-banner.component';
import { CardsService, NoCardError } from '../../services/cards.service';

/** Translation key of the message shown when the POST outcome is unknown (network error, 503, 504). */
export const AMBIGUOUS_CARD_PAYMENT_KEY = 'cards.pay.confirm.ambiguousSubmit';

type Step = 'form' | 'confirm';
export type PayOption = 'total' | 'minimum' | 'other';
type FieldName = 'amount' | 'accountNumber';
type LoadState = 'loading' | 'error' | 'nothing' | 'inProgress' | 'ready';

const ERROR_FIELDS: Record<string, FieldName> = {
  ACCOUNT_NOT_FOUND: 'accountNumber',
  CURRENCY_NOT_SUPPORTED: 'accountNumber',
  PAYMENT_EXCEEDS_BALANCE: 'amount'
};

const FIELD_NAMES: readonly string[] = ['amount', 'accountNumber'];

@Component({
  selector: 'app-pay',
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
    MatRadioModule,
    MatSelectModule,
    AccountNumberPipe,
    DateTimePipe,
    MoneyPipe,
    TranslocoPipe,
    EmptyStateComponent,
    ErrorStateComponent,
    CardBlockedBannerComponent
  ],
  templateUrl: './pay.component.html',
  styleUrl: './pay.component.scss'
})
export class PayComponent {
  private readonly fb = inject(FormBuilder);
  private readonly cards = inject(CardsService);
  private readonly accountsService = inject(AccountsService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly injector = inject(Injector);
  private readonly language = inject(LanguageService);

  readonly typeKeys = ACCOUNT_TYPE_KEYS;

  readonly card = signal<CardResponse | null>(null);
  /** The user's accounts in ARS (cards are paid only from ARS accounts). */
  readonly accounts = signal<AccountResponse[]>([]);
  readonly loadState = signal<LoadState>('loading');
  readonly loadError = signal<string | null>(null);
  /** Id of the payment in progress, when there is one. */
  readonly pendingPaymentId = signal<string | null>(null);

  readonly step = signal<Step>('form');
  readonly submitting = signal(false);
  private submitted = false;
  readonly ambiguousSubmit = signal(false);
  readonly submitError = signal<string | null>(null);
  readonly returnReason = signal<string | null>(null);

  private readonly fieldErrors = signal<Partial<Record<FieldName, string>>>({});

  readonly form = this.fb.group({
    option: this.fb.nonNullable.control<PayOption>('total'),
    otherAmount: this.fb.nonNullable.control({ value: '', disabled: true }, [
      Validators.required,
      amountFormatValidator(() => this.language.active()),
      amountGreaterThanZeroValidator(() => this.language.active()),
      this.exceedsOutstandingValidator()
    ]),
    accountNumber: this.fb.nonNullable.control('', [Validators.required, this.serverErrorValidator('accountNumber')])
  });

  readonly formValue = toSignal(this.form.valueChanges, { initialValue: this.form.getRawValue() });

  readonly last = computed(() => this.card()?.lastStatement ?? null);

  /** `min(outstanding, max(0, minimum - paidSinceClosing))`, in cents. */
  readonly remainingMinimum = computed(() => {
    const last = this.last();
    return last ? remainingMinimum(last.minimumPayment, last.paidSinceClosing, last.outstanding) : null;
  });

  /** The "Minimum payment" option: not covered yet, something left, and different from the total. */
  readonly showMinimum = computed(() => {
    const last = this.last();
    const minimum = this.remainingMinimum();
    return !!last && !!minimum && !last.minimumCovered && isPositive(minimum) && compareAmounts(minimum, last.outstanding) !== 0;
  });

  readonly option = computed<PayOption>(() => {
    const option = this.formValue().option ?? 'total';
    return option === 'minimum' && !this.showMinimum() ? 'total' : option;
  });

  readonly normalizedOther = computed(() => normalizeAmount(this.formValue().otherAmount ?? '', this.language.active()));

  /** The amount that will be paid, as an API string; `null` while the form is incomplete. */
  readonly amountToPay = computed<string | null>(() => {
    const last = this.last();
    switch (this.option()) {
      case 'total':
        return last?.outstanding ?? null;
      case 'minimum':
        return this.remainingMinimum();
      default:
        return this.normalizedOther();
    }
  });

  readonly selectedAccount = computed<AccountResponse | undefined>(() =>
    this.accounts().find((account) => account.accountNumber === this.formValue().accountNumber)
  );

  /** The amount is above the account's balance: a warning, never a block (the backend decides). */
  readonly lowBalance = computed(() => {
    const account = this.selectedAccount();
    const amount = this.amountToPay();
    return !!account && !!amount && compareAmounts(amount, account.balance) > 0;
  });

  readonly amountError = computed(() => this.fieldErrors().amount ?? null);

  private readonly validityTick = signal(0);

  readonly canContinue = computed(() => {
    this.validityTick();
    this.formValue();
    return this.form.valid && !this.amountError() && !!this.selectedAccount() && !!this.amountToPay();
  });

  readonly optionLabelKey = computed(() => `cards.pay.option.${this.option()}`);

  private readonly accountSelect = viewChild<MatSelect>('accountSelect');
  private readonly otherInput = viewChild<ElementRef<HTMLInputElement>>('otherInput');
  private readonly confirmHeading = viewChild<ElementRef<HTMLElement>>('confirmHeading');

  constructor() {
    revalidateOnLanguageChange(() => this.language.active(), this.form.controls.otherAmount);
    this.form.controls.option.valueChanges.pipe(takeUntilDestroyed(inject(DestroyRef))).subscribe((option) => {
      if (option === 'other') {
        this.form.controls.otherAmount.enable({ emitEvent: false });
      } else {
        this.form.controls.otherAmount.disable({ emitEvent: false });
      }
    });
    this.form.valueChanges.pipe(takeUntilDestroyed(inject(DestroyRef))).subscribe(() => this.onInputsChanged());
    this.load();
  }

  load(): void {
    this.loadState.set('loading');
    this.cards
      .loadCard()
      .pipe(
        switchMap((card) => {
          if (!card) {
            throw new NoCardError();
          }
          this.card.set(card);
          return forkJoin({ accounts: this.accountsService.list(), payments: this.cards.payments(0, 1) });
        })
      )
      .subscribe({
        next: ({ accounts, payments }) => {
          this.accounts.set(accounts.filter((account) => account.currency === 'ARS'));
          this.applyState(payments.content[0] ?? null);
        },
        error: (error: HttpErrorResponse | NoCardError) => {
          if (error instanceof NoCardError) {
            this.router.navigate(['/cards']);
            return;
          }
          this.loadError.set(keyForProblemDetail(error.error as ProblemDetail | undefined));
          this.loadState.set('error');
        }
      });
  }

  private applyState(newest: CardPaymentResponse | null): void {
    const card = this.card();
    if (newest?.status === 'PENDING') {
      this.pendingPaymentId.set(newest.id);
      this.loadState.set('inProgress');
      return;
    }
    if (!card || !hasOutstanding(card)) {
      this.loadState.set('nothing');
      return;
    }
    this.loadState.set('ready');
    this.preselectAccount();
    this.revalidate();
  }

  /** `?account=<number>` preselects the account when it is a valid ARS account. */
  private preselectAccount(): void {
    const number = this.route.snapshot.queryParamMap.get('account');
    const account = this.accounts().find((a) => a.accountNumber === number);
    if (account && !this.form.controls.accountNumber.value) {
      this.form.controls.accountNumber.setValue(account.accountNumber);
    }
  }

  /** After a rejection that changes the figures: reload the card (and the pending payment) quietly. */
  private reloadCard(): void {
    this.cards.loadCard().subscribe({ next: (card) => card && this.card.set(card) });
  }

  private exceedsOutstandingValidator(): ValidatorFn {
    return (control: AbstractControl): ValidationErrors | null => {
      const amount = normalizeAmount(control.value, this.language.active());
      const outstanding = this.card()?.lastStatement?.outstanding;
      return amount && outstanding && compareAmounts(amount, outstanding) > 0 ? { exceedsOutstanding: true } : null;
    };
  }

  private serverErrorValidator(field: FieldName): ValidatorFn {
    return () => {
      const key = this.fieldErrors()[field];
      return key ? { server: key } : null;
    };
  }

  private revalidate(): void {
    for (const control of Object.values(this.form.controls)) {
      control.updateValueAndValidity({ emitEvent: false });
    }
    this.validityTick.update((n) => n + 1);
  }

  private onInputsChanged(): void {
    this.fieldErrors.set({});
    this.revalidate();
    this.returnReason.set(null);
    this.submitError.set(null);
  }

  /** Server-side message key of the account control, if any. */
  accountServerError(): string | null {
    const error = this.form.controls.accountNumber.errors?.['server'];
    return typeof error === 'string' ? error : null;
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
    const amount = this.amountToPay();
    const accountNumber = this.form.controls.accountNumber.value;
    if (!this.canContinue() || !amount) {
      this.step.set('form');
      return;
    }

    this.submitError.set(null);
    this.ambiguousSubmit.set(false);
    this.submitting.set(true);

    this.cards.createPayment({ accountNumber, amount }).subscribe({
      next: (response) => {
        const body = response.body;
        if (body) {
          // Stay disabled: a second POST would be a second payment.
          this.submitted = true;
          this.router.navigate(['/cards/payments', body.id]);
        } else {
          this.submitting.set(false);
          this.ambiguousSubmit.set(true);
          this.submitError.set(AMBIGUOUS_CARD_PAYMENT_KEY);
        }
      },
      error: (error: HttpErrorResponse | NoCardError) => {
        this.submitting.set(false);
        if (error instanceof NoCardError) {
          this.router.navigate(['/cards']);
          return;
        }
        if (isAmbiguousFailure(error.status)) {
          this.ambiguousSubmit.set(true);
          this.submitError.set(AMBIGUOUS_CARD_PAYMENT_KEY);
          return;
        }
        this.applyServerError(error.error as ProblemDetail | undefined);
      }
    });
  }

  private applyServerError(problem: ProblemDetail | undefined): void {
    const code = problem?.errorCode ?? '';

    if (code === 'CARD_NOT_FOUND') {
      this.router.navigate(['/cards']);
      return;
    }
    if (code === 'NOTHING_TO_PAY') {
      this.reloadCard();
      this.loadState.set('nothing');
      return;
    }
    if (code === 'PAYMENT_IN_PROGRESS') {
      this.cards.payments(0, 1).subscribe({
        next: (page) => {
          const newest = page.content[0];
          this.pendingPaymentId.set(newest?.status === 'PENDING' ? newest.id : null);
          this.loadState.set('inProgress');
        },
        error: () => {
          this.pendingPaymentId.set(null);
          this.loadState.set('inProgress');
        }
      });
      return;
    }

    const message = keyForProblemDetail(problem);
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

    if (code === 'PAYMENT_EXCEEDS_BALANCE') {
      // The outstanding may have changed: reload it and let the user choose again.
      this.reloadCard();
    }
    if (!target) {
      this.submitError.set(message);
      return;
    }
    this.returnReason.set(message);
    this.step.set('form');
    this.focusField(target);
  }

  private flagField(field: FieldName, key: string): void {
    this.fieldErrors.update((errors) => ({ ...errors, [field]: key }));
    if (field === 'accountNumber') {
      this.form.controls.accountNumber.updateValueAndValidity({ emitEvent: false });
      this.form.controls.accountNumber.markAsTouched();
    }
    this.validityTick.update((n) => n + 1);
  }

  private focusField(field: FieldName): void {
    afterNextRender(
      () => {
        if (field === 'accountNumber') {
          this.accountSelect()?.focus();
        } else {
          this.otherInput()?.nativeElement.focus();
        }
      },
      { injector: this.injector }
    );
  }
}
