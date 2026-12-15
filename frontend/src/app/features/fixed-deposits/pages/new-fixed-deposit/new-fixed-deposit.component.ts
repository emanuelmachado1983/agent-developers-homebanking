import { HttpErrorResponse } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { Component, DestroyRef, ElementRef, Injector, afterNextRender, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidatorFn, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatSelect, MatSelectModule } from '@angular/material/select';
import { MatSnackBar } from '@angular/material/snack-bar';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';
import { EMPTY, Subject, catchError, map, of, switchMap, timer } from 'rxjs';
import {
  AccountResponse,
  Currency,
  FixedDepositLimit,
  FixedDepositQuoteResponse,
  FixedDepositRate,
  FixedDepositRatesResponse,
  ProblemDetail
} from '../../../../core/api/models';
import { isAmbiguousFailure, keyForFieldError, keyForProblemDetail } from '../../../../core/errors/error-messages';
import { LanguageService } from '../../../../core/i18n/language.service';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../../shared/components/error-state/error-state.component';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { DateTimePipe } from '../../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { RatePipe } from '../../../../shared/pipes/rate.pipe';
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
import { FixedDepositsService } from '../../services/fixed-deposits.service';

const MAX_AMOUNT = 1_000_000;

/** The quote is requested this long after the last change of the inputs. */
export const QUOTE_DEBOUNCE_MS = 400;

/** Translation key of the message shown when the POST outcome is unknown (network error, 503, 504). */
export const AMBIGUOUS_SUBMIT_KEY = 'fixedDeposits.confirm.ambiguousSubmit';

type Step = 'form' | 'confirm';
type FieldName = 'accountNumber' | 'amount' | 'termDays';
type LoadState = 'loading' | 'ready' | 'noAccounts' | 'error';

/** What a quote is for. Two quotes are for the same inputs when all three values are equal. */
export interface QuoteRequest {
  currency: Currency;
  amount: string;
  termDays: number;
}

export type QuoteState =
  | { kind: 'idle' }
  | { kind: 'loading' }
  | { kind: 'ok'; request: QuoteRequest; quote: FixedDepositQuoteResponse }
  /** `field` is where the message is shown; `null` for errors that don't belong to a field (retry in the card). */
  | { kind: 'error'; request: QuoteRequest; key: string; field: FieldName | null };

/** Quote and POST errors that belong to one field. */
const ERROR_FIELDS: Record<string, FieldName> = {
  TERM_NOT_OFFERED: 'termDays',
  AMOUNT_BELOW_MINIMUM: 'amount',
  PAYOUT_ABOVE_MAXIMUM: 'amount',
  ACCOUNT_NOT_FOUND: 'accountNumber'
};

const FIELD_NAMES: readonly string[] = ['accountNumber', 'amount', 'termDays'];

function sameRequest(a: QuoteRequest | null, b: QuoteRequest | null): boolean {
  return !!a && !!b && a.currency === b.currency && a.amount === b.amount && a.termDays === b.termDays;
}

@Component({
  selector: 'app-new-fixed-deposit',
  standalone: true,
  imports: [
    NgTemplateOutlet,
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressBarModule,
    MatProgressSpinnerModule,
    MatSelectModule,
    AccountNumberPipe,
    DateTimePipe,
    MoneyPipe,
    RatePipe,
    TranslocoPipe,
    EmptyStateComponent,
    ErrorStateComponent
  ],
  templateUrl: './new-fixed-deposit.component.html',
  styleUrl: './new-fixed-deposit.component.scss'
})
export class NewFixedDepositComponent {
  private readonly fb = inject(FormBuilder);
  private readonly accountsService = inject(AccountsService);
  private readonly fixedDeposits = inject(FixedDepositsService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly snackBar = inject(MatSnackBar);
  private readonly injector = inject(Injector);
  private readonly language = inject(LanguageService);
  private readonly transloco = inject(TranslocoService);

  readonly typeKeys = ACCOUNT_TYPE_KEYS;

  readonly accounts = signal<AccountResponse[]>([]);
  readonly rates = signal<FixedDepositRatesResponse | null>(null);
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
   * Messages (translation keys) a rejected quote or POST attached to a field. Kept outside the controls and read by a
   * validator: Angular re-runs the validators when a field is rendered again (going back to the form), which would
   * erase errors set by hand.
   */
  private readonly fieldErrors = signal<Partial<Record<FieldName, string>>>({});

  readonly form = this.fb.group({
    accountNumber: this.fb.nonNullable.control('', [Validators.required, this.serverErrorValidator('accountNumber')]),
    amount: this.fb.nonNullable.control('', [
      this.serverErrorValidator('amount'),
      Validators.required,
      amountFormatValidator(() => this.language.active()),
      amountGreaterThanZeroValidator(() => this.language.active()),
      amountMaxValidator(MAX_AMOUNT, () => this.language.active())
    ]),
    termDays: this.fb.control<number | null>(null, [Validators.required, this.serverErrorValidator('termDays')])
  });

  // Reactive-form values are not signals: bridge them so computed() values stay in sync.
  readonly formValue = toSignal(this.form.valueChanges, { initialValue: this.form.getRawValue() });

  readonly selectedAccount = computed<AccountResponse | undefined>(() =>
    this.accounts().find((account) => account.accountNumber === this.formValue().accountNumber)
  );

  /** Rates of the selected account's currency, in the order of the API (one option per offered term). */
  readonly termOptions = computed<FixedDepositRate[]>(() => {
    const currency = this.selectedAccount()?.currency;
    return currency ? (this.rates()?.rates ?? []).filter((rate) => rate.currency === currency) : [];
  });

  readonly limit = computed<FixedDepositLimit | undefined>(() => {
    const currency = this.selectedAccount()?.currency;
    return this.rates()?.limits.find((limit) => limit.currency === currency);
  });

  readonly normalizedAmount = computed(() => normalizeAmount(this.formValue().amount ?? '', this.language.active()));

  readonly amountExceedsBalance = computed(() => {
    const account = this.selectedAccount();
    const amount = this.normalizedAmount();
    return !!account && !!amount && isAmountGreater(amount, account.balance);
  });

  /** The inputs the quote is for; `null` while any of them is missing or invalid. */
  readonly currentRequest = signal<QuoteRequest | null>(null);
  readonly quote = signal<QuoteState>({ kind: 'idle' });

  /** The quote that matches exactly the inputs on screen, if there is one. */
  readonly matchingQuote = computed<FixedDepositQuoteResponse | null>(() => {
    const state = this.quote();
    return state.kind === 'ok' && sameRequest(state.request, this.currentRequest()) ? state.quote : null;
  });

  readonly canContinue = computed(() => this.matchingQuote() !== null);

  /** Message of a quote error that doesn't belong to a field (shown in the card, with retry). */
  readonly quoteCardError = computed(() => {
    const state = this.quote();
    return state.kind === 'error' && state.field === null ? state.key : null;
  });

  private readonly requests$ = new Subject<QuoteRequest | null>();
  private readonly accountSelect = viewChild<MatSelect>('accountSelect');
  private readonly termSelect = viewChild<MatSelect>('termSelect');
  private readonly amountInput = viewChild<ElementRef<HTMLInputElement>>('amountInput');
  private readonly confirmHeading = viewChild<ElementRef<HTMLElement>>('confirmHeading');

  constructor() {
    revalidateOnLanguageChange(() => this.language.active(), this.form.controls.amount);
    this.form.valueChanges.pipe(takeUntilDestroyed(inject(DestroyRef))).subscribe(() => this.onInputsChanged());

    // Debounced; a new request (or invalid inputs) cancels the one in flight, so only the last answer is shown.
    this.requests$
      .pipe(
        switchMap((request) =>
          request === null
            ? EMPTY
            : timer(QUOTE_DEBOUNCE_MS).pipe(
                switchMap(() =>
                  this.fixedDeposits.quote(request.currency, request.amount, request.termDays).pipe(
                    map((quote): QuoteState => ({ kind: 'ok', request, quote })),
                    catchError((error: HttpErrorResponse) => of(this.quoteError(request, error)))
                  )
                )
              )
        ),
        takeUntilDestroyed(inject(DestroyRef))
      )
      .subscribe((state) => this.applyQuoteState(state));

    this.load();
  }

  load(): void {
    this.loadState.set('loading');
    this.accountsService.list().subscribe({
      next: (accounts) => {
        this.accounts.set(accounts);
        this.fixedDeposits.rates().subscribe({
          next: (rates) => {
            this.rates.set(rates);
            if (accounts.length === 0) {
              this.loadState.set('noAccounts');
              return;
            }
            this.loadState.set('ready');
            this.preselectAccount(accounts);
          },
          error: (error: HttpErrorResponse) => this.failLoading(error)
        });
      },
      error: (error: HttpErrorResponse) => this.failLoading(error)
    });
  }

  private failLoading(error: HttpErrorResponse): void {
    this.loadError.set(keyForProblemDetail(error.error as ProblemDetail | undefined));
    this.loadState.set('error');
  }

  /** `?account=<number>` selects that account when it is one of the user's. */
  private preselectAccount(accounts: AccountResponse[]): void {
    const requested = this.route.snapshot.queryParamMap.get('account');
    if (requested && accounts.some((account) => account.accountNumber === requested)) {
      this.form.controls.accountNumber.setValue(requested);
    }
  }

  private buildRequest(): QuoteRequest | null {
    const { accountNumber, amount, termDays } = this.form.getRawValue();
    const account = this.accounts().find((a) => a.accountNumber === accountNumber);
    const normalized = normalizeAmount(amount, this.language.active());
    const offered = !!account && this.termOptions().some((rate) => rate.termDays === termDays);
    const valid = this.form.controls.accountNumber.valid && this.form.controls.amount.valid && this.form.controls.termDays.valid;
    if (!account || !normalized || termDays === null || !offered || !valid) {
      return null;
    }
    return { currency: account.currency, amount: normalized, termDays };
  }

  private onInputsChanged(): void {
    // Errors of a rejected quote or POST belong to the old inputs: validators run again and clear them.
    this.fieldErrors.set({});
    for (const control of Object.values(this.form.controls)) {
      control.updateValueAndValidity({ emitEvent: false });
    }
    this.returnReason.set(null);
    this.submitError.set(null);
    const request = this.buildRequest();
    this.currentRequest.set(request);
    this.quote.set(request ? { kind: 'loading' } : { kind: 'idle' });
    this.requests$.next(request);
  }

  /** Re-requests the quote for the current inputs (retry button). */
  retryQuote(): void {
    const request = this.currentRequest();
    if (request) {
      this.quote.set({ kind: 'loading' });
      this.requests$.next(request);
    }
  }

  private quoteError(request: QuoteRequest, error: HttpErrorResponse): QuoteState {
    const problem = error.error as ProblemDetail | undefined;
    const field = ERROR_FIELDS[problem?.errorCode ?? ''] ?? null;
    return { kind: 'error', request, key: keyForProblemDetail(problem), field: field === 'accountNumber' ? null : field };
  }

  private applyQuoteState(state: QuoteState): void {
    this.quote.set(state);
    if (state.kind === 'error' && state.field) {
      this.flagField(state.field, state.key);
    }
  }

  /** Shows `key` as the error of the field (next to it) until the user edits something. */
  private flagField(field: FieldName, key: string): void {
    const control: AbstractControl = this.form.controls[field];
    this.fieldErrors.update((errors) => ({ ...errors, [field]: key }));
    control.updateValueAndValidity({ emitEvent: false });
    control.markAsTouched();
  }

  private serverErrorValidator(field: FieldName): ValidatorFn {
    return () => {
      const key = this.fieldErrors()[field];
      return key ? { server: key } : null;
    };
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
    const request = this.currentRequest();
    if (this.submitting() || this.submitted) {
      return;
    }
    if (!request || !this.canContinue()) {
      this.step.set('form');
      return;
    }

    this.submitError.set(null);
    this.ambiguousSubmit.set(false);
    this.submitting.set(true);

    this.fixedDeposits
      .create({ accountNumber: this.form.getRawValue().accountNumber, amount: request.amount, termDays: request.termDays })
      .subscribe({
        next: (response) => {
          const body = response.body;
          if (body) {
            // Stay disabled: the detail screen is a lazy chunk and a second POST would debit the account twice.
            this.submitted = true;
            this.snackBar.open(this.transloco.translate('fixedDeposits.confirm.sent'), this.transloco.translate('common.actions.close'), {
              duration: 4000,
              politeness: 'polite'
            });
            this.router.navigate(['/fixed-deposits', body.id]);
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
    const byCode = ERROR_FIELDS[problem?.errorCode ?? ''];
    if (!target && byCode) {
      target = byCode;
      this.flagField(byCode, message);
    }

    if (!target) {
      // Not about a field: stay on the confirmation and let the user try again.
      this.submitError.set(message);
      return;
    }
    // The inputs were rejected: the quote no longer allows continuing until the user changes something.
    this.currentRequest.set(null);
    this.returnReason.set(message);
    this.step.set('form');
    this.focusField(target);
  }

  private focusField(field: FieldName): void {
    afterNextRender(
      () => {
        switch (field) {
          case 'accountNumber':
            this.accountSelect()?.focus();
            break;
          case 'termDays':
            this.termSelect()?.focus();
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
