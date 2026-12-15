import { HttpErrorResponse } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { Component, DestroyRef, ElementRef, Injector, afterNextRender, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, ValidatorFn, Validators } from '@angular/forms';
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
import { EMPTY, Subject, catchError, forkJoin, map, of, switchMap, timer } from 'rxjs';
import {
  AccountResponse,
  LoanOfferResponse,
  LoanQuoteResponse,
  LoanRate,
  ProblemDetail
} from '../../../../core/api/models';
import { isAmbiguousFailure, keyForFieldError, keyForProblemDetail } from '../../../../core/errors/error-messages';
import { Language, LanguageService } from '../../../../core/i18n/language.service';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../../shared/components/error-state/error-state.component';
import { LoanScheduleComponent } from '../../../../shared/components/loan-schedule/loan-schedule.component';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { RatePipe } from '../../../../shared/pipes/rate.pipe';
import {
  amountFormatValidator,
  amountGreaterThanZeroValidator,
  normalizeAmount,
  revalidateOnLanguageChange
} from '../../../../shared/validators/amount.validator';
import { ACCOUNT_TYPE_KEYS } from '../../../accounts/account-labels';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { isAmountGreater } from '../../../../shared/validators/amount-compare';
import { isActiveLoan } from '../../loan-helpers';
import { LoansService } from '../../services/loans.service';

/** The quote is requested this long after the last change of the inputs. */
export const QUOTE_DEBOUNCE_MS = 400;

/** Translation key of the message shown when the POST outcome is unknown (network error, 503, 504). */
export const AMBIGUOUS_SUBMIT_KEY = 'loans.confirm.ambiguousSubmit';

type Step = 'form' | 'confirm';
type FieldName = 'accountNumber' | 'amount' | 'termMonths';
type LoadState = 'loading' | 'ready' | 'blocked' | 'error';

/** What a quote is for: two quotes are for the same inputs when both values are equal. */
export interface QuoteRequest {
  amount: string;
  termMonths: number;
}

export type QuoteState =
  | { kind: 'idle' }
  | { kind: 'loading' }
  | { kind: 'ok'; request: QuoteRequest; quote: LoanQuoteResponse }
  /** `field` is where the message is shown; `null` for errors that don't belong to a field (retry in the card). */
  | { kind: 'error'; request: QuoteRequest; key: string; field: FieldName | null };

/** Quote and POST errors that belong to one field. */
const ERROR_FIELDS: Record<string, FieldName> = {
  TERM_NOT_OFFERED: 'termMonths',
  AMOUNT_BELOW_MINIMUM: 'amount',
  AMOUNT_ABOVE_MAXIMUM: 'amount',
  ACCOUNT_NOT_FOUND: 'accountNumber',
  CURRENCY_NOT_SUPPORTED: 'accountNumber'
};

const FIELD_NAMES: readonly string[] = ['accountNumber', 'amount', 'termMonths'];

function sameRequest(a: QuoteRequest | null, b: QuoteRequest | null): boolean {
  return !!a && !!b && a.amount === b.amount && a.termMonths === b.termMonths;
}

/** Amount between the limits of the offer. Compares the decimal strings; no floating point on money. */
function amountRangeValidator(offer: () => LoanOfferResponse | null, language: () => Language): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const limits = offer();
    const normalized = normalizeAmount(control.value, language());
    if (!limits || normalized === null) {
      return null;
    }
    if (isAmountGreater(limits.minimumAmount, normalized)) {
      return { amountRange: true };
    }
    return isAmountGreater(normalized, limits.maximumAmount) ? { amountRange: true } : null;
  };
}

@Component({
  selector: 'app-new-loan',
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
    MoneyPipe,
    RatePipe,
    TranslocoPipe,
    ErrorStateComponent,
    EmptyStateComponent,
    LoanScheduleComponent
  ],
  templateUrl: './new-loan.component.html',
  styleUrl: './new-loan.component.scss'
})
export class NewLoanComponent {
  private readonly fb = inject(FormBuilder);
  private readonly accountsService = inject(AccountsService);
  private readonly loans = inject(LoansService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly snackBar = inject(MatSnackBar);
  private readonly injector = inject(Injector);
  private readonly language = inject(LanguageService);
  private readonly transloco = inject(TranslocoService);

  readonly typeKeys = ACCOUNT_TYPE_KEYS;

  readonly accounts = signal<AccountResponse[]>([]);
  readonly offer = signal<LoanOfferResponse | null>(null);
  readonly loadState = signal<LoadState>('loading');
  /** Translation key of the load error. */
  readonly loadError = signal<string | null>(null);
  /** Id of the loan in progress that blocks the form (D-015-04); `null` when it could not be found. */
  readonly activeLoanId = signal<string | null>(null);

  readonly step = signal<Step>('form');
  readonly submitting = signal(false);
  /** Set once the POST was accepted: the button stays disabled until navigation (no second POST). */
  private submitted = false;
  readonly ambiguousSubmit = signal(false);
  /** Translation key of an error of the POST that doesn't belong to a field (shown in the confirmation). */
  readonly submitError = signal<string | null>(null);
  /** Why the user was sent back to the form (translation key; role="alert"). */
  readonly returnReason = signal<string | null>(null);
  readonly scheduleOpen = signal(false);

  /**
   * Messages (translation keys) a rejected quote or POST attached to a field. Kept outside the controls and read by a
   * validator: Angular re-runs the validators when a field is rendered again, which would erase errors set by hand.
   */
  private readonly fieldErrors = signal<Partial<Record<FieldName, string>>>({});

  readonly form = this.fb.group({
    accountNumber: this.fb.nonNullable.control('', [Validators.required, this.serverErrorValidator('accountNumber')]),
    amount: this.fb.nonNullable.control('', [
      this.serverErrorValidator('amount'),
      Validators.required,
      amountFormatValidator(() => this.language.active()),
      amountGreaterThanZeroValidator(() => this.language.active()),
      amountRangeValidator(() => this.offer(), () => this.language.active())
    ]),
    termMonths: this.fb.control<number | null>(null, [Validators.required, this.serverErrorValidator('termMonths')])
  });

  readonly formValue = toSignal(this.form.valueChanges, { initialValue: this.form.getRawValue() });

  /** Only ARS accounts can take a loan. */
  readonly arsAccounts = computed(() => this.accounts().filter((account) => account.currency === 'ARS'));

  readonly selectedAccount = computed<AccountResponse | undefined>(() =>
    this.arsAccounts().find((account) => account.accountNumber === this.formValue().accountNumber)
  );

  /** Offered terms with their rates, in the order of the API. */
  readonly termOptions = computed<LoanRate[]>(() => this.offer()?.rates ?? []);

  /** The inputs the quote is for; `null` while any of them is missing or invalid. */
  readonly currentRequest = signal<QuoteRequest | null>(null);
  readonly quote = signal<QuoteState>({ kind: 'idle' });

  /** The quote that matches exactly the inputs on screen, if there is one. */
  readonly matchingQuote = computed<LoanQuoteResponse | null>(() => {
    const state = this.quote();
    return state.kind === 'ok' && sameRequest(state.request, this.currentRequest()) ? state.quote : null;
  });

  readonly canContinue = computed(() => this.matchingQuote() !== null && this.selectedAccount() !== undefined);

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
                  this.loans.quote(request.amount, request.termMonths).pipe(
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
    forkJoin({
      offer: this.loans.offer(),
      accounts: this.accountsService.list(),
      newest: this.loans.list(0, 1)
    }).subscribe({
      next: ({ offer, accounts, newest }) => {
        this.offer.set(offer);
        this.accounts.set(accounts);
        const latest = newest.content[0];
        if (latest && isActiveLoan(latest)) {
          this.blockWith(latest.id);
          return;
        }
        this.loadState.set('ready');
        this.preselect();
      },
      error: (error: HttpErrorResponse) => {
        this.loadError.set(keyForProblemDetail(error.error as ProblemDetail | undefined));
        this.loadState.set('error');
      }
    });
  }

  private blockWith(loanId: string | null): void {
    this.activeLoanId.set(loanId);
    this.loadState.set('blocked');
  }

  /** `?account`, `?amount` and `?term` fill the form when they are valid (and the account is an ARS one). */
  private preselect(): void {
    const params = this.route.snapshot.queryParamMap;
    const account = params.get('account');
    if (account && this.arsAccounts().some((a) => a.accountNumber === account)) {
      this.form.controls.accountNumber.setValue(account);
    }
    const amount = params.get('amount');
    if (amount && /^\d+(\.\d{1,2})?$/.test(amount)) {
      const text = this.language.active() === 'es' ? amount.replace('.', ',') : amount;
      this.form.controls.amount.setValue(text);
    }
    const term = Number(params.get('term'));
    if (params.get('term') && this.termOptions().some((rate) => rate.termMonths === term)) {
      this.form.controls.termMonths.setValue(term);
    }
    // Exactly one ARS account and none chosen: preselect it.
    if (!this.form.controls.accountNumber.value && this.arsAccounts().length === 1) {
      this.form.controls.accountNumber.setValue(this.arsAccounts()[0].accountNumber);
    }
  }

  private buildRequest(): QuoteRequest | null {
    const { amount, termMonths } = this.form.getRawValue();
    const normalized = normalizeAmount(amount, this.language.active());
    const offered = this.termOptions().some((rate) => rate.termMonths === termMonths);
    if (!normalized || termMonths === null || !offered || !this.form.controls.amount.valid || !this.form.controls.termMonths.valid) {
      return null;
    }
    return { amount: normalized, termMonths };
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
    const previous = this.currentRequest();
    const state = this.quote();
    // Same amount and term (account change, language switch): keep the quote on screen, don't ask again.
    if (request && sameRequest(request, previous) && (state.kind === 'ok' || state.kind === 'loading')) {
      return;
    }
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

  toggleSchedule(): void {
    this.scheduleOpen.update((open) => !open);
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

    this.loans
      .create({ accountNumber: this.form.getRawValue().accountNumber, amount: request.amount, termMonths: request.termMonths })
      .subscribe({
        next: (response) => {
          const body = response.body;
          if (body) {
            // Stay disabled until the detail screen (a lazy chunk) opens: a second POST would be refused anyway.
            this.submitted = true;
            this.snackBar.open(this.transloco.translate('loans.confirm.sent'), this.transloco.translate('common.actions.close'), {
              duration: 4000,
              politeness: 'polite'
            });
            this.router.navigate(['/loans', body.id]);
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
    if (problem?.errorCode === 'ACTIVE_LOAN_EXISTS') {
      this.showActiveLoanBlock();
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

  /** Race with another tab (409): look for the loan in progress to link to it. */
  private showActiveLoanBlock(): void {
    this.loans.list(0, 1).subscribe({
      next: (page) => {
        const latest = page.content[0];
        this.blockWith(latest && isActiveLoan(latest) ? latest.id : null);
      },
      error: () => this.blockWith(null)
    });
  }

  private focusField(field: FieldName): void {
    afterNextRender(
      () => {
        switch (field) {
          case 'accountNumber':
            this.accountSelect()?.focus();
            break;
          case 'termMonths':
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
