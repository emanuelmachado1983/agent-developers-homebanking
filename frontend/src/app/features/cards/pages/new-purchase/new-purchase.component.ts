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
import { Router, RouterLink } from '@angular/router';
import { TranslocoPipe } from '@jsverse/transloco';
import { forkJoin } from 'rxjs';
import { CardResponse, Merchant, ProblemDetail, PurchaseResponse } from '../../../../core/api/models';
import { isAmbiguousFailure, keyForFieldError, keyForProblemDetail } from '../../../../core/errors/error-messages';
import { LanguageService } from '../../../../core/i18n/language.service';
import { ErrorStateComponent } from '../../../../shared/components/error-state/error-state.component';
import { DateTimePipe } from '../../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import {
  amountFormatValidator,
  amountGreaterThanZeroValidator,
  normalizeAmount,
  revalidateOnLanguageChange
} from '../../../../shared/validators/amount.validator';
import { INSTALLMENT_OPTIONS, categoryIcon, categoryKey } from '../../card-helpers';
import { compareAmounts, installmentMinimum, meetsInstallmentMinimum, splitInstallments } from '../../card-money';
import { CardBlockedBannerComponent } from '../../components/blocked-banner.component';
import { CardsService, NoCardError } from '../../services/cards.service';

/** Translation key of the message shown when the POST outcome is unknown (network error, 503, 504). */
export const AMBIGUOUS_PURCHASE_KEY = 'cards.purchase.confirm.ambiguousSubmit';

type Step = 'form' | 'confirm' | 'result';
type FieldName = 'merchantId' | 'amount' | 'installments';
type LoadState = 'loading' | 'ready' | 'blocked' | 'error';

/** POST errors that belong to one field. */
const ERROR_FIELDS: Record<string, FieldName> = {
  MERCHANT_NOT_FOUND: 'merchantId',
  INSTALLMENTS_NOT_OFFERED: 'installments',
  AMOUNT_TOO_LOW_FOR_INSTALLMENTS: 'installments',
  INSUFFICIENT_CREDIT: 'amount'
};

const FIELD_NAMES: readonly string[] = ['merchantId', 'amount', 'installments'];

export interface InstallmentPreview {
  count: number;
  /** Amount of installments 1..n-1 (the only one when `count` is 1). */
  share: string;
  /** Amount of the last installment. */
  last: string;
  lastDiffers: boolean;
}

@Component({
  selector: 'app-new-purchase',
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
    DateTimePipe,
    MoneyPipe,
    TranslocoPipe,
    ErrorStateComponent,
    CardBlockedBannerComponent
  ],
  templateUrl: './new-purchase.component.html',
  styleUrl: './new-purchase.component.scss'
})
export class NewPurchaseComponent {
  private readonly fb = inject(FormBuilder);
  private readonly cards = inject(CardsService);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly language = inject(LanguageService);

  readonly categoryKey = categoryKey;
  readonly categoryIcon = categoryIcon;
  readonly options = INSTALLMENT_OPTIONS;

  readonly card = signal<CardResponse | null>(null);
  readonly merchants = signal<Merchant[]>([]);
  readonly loadState = signal<LoadState>('loading');
  /** Translation key of the load error. */
  readonly loadError = signal<string | null>(null);
  /** The card became BLOCKED while the user was here (the POST said so): the banner announces itself. */
  readonly announceBlocked = signal(false);

  readonly step = signal<Step>('form');
  readonly submitting = signal(false);
  /** Set once the POST was accepted: no second POST until the user starts another purchase. */
  private submitted = false;
  readonly ambiguousSubmit = signal(false);
  /** Translation key of an error of the POST that doesn't belong to a field (shown in the confirmation). */
  readonly submitError = signal<string | null>(null);
  /** Why the user was sent back to the form (translation key; role="alert"). */
  readonly returnReason = signal<string | null>(null);
  /** The purchase as the API returned it. */
  readonly result = signal<PurchaseResponse | null>(null);

  /** Messages (translation keys) a rejected POST attached to a field; read by a validator (see new-payment). */
  private readonly fieldErrors = signal<Partial<Record<FieldName, string>>>({});

  readonly form = this.fb.group({
    merchantId: this.fb.nonNullable.control('', [Validators.required, this.serverErrorValidator('merchantId')]),
    amount: this.fb.nonNullable.control('', [
      this.serverErrorValidator('amount'),
      Validators.required,
      amountFormatValidator(() => this.language.active()),
      amountGreaterThanZeroValidator(() => this.language.active()),
      this.availableCreditValidator()
    ]),
    installments: this.fb.nonNullable.control(1, [this.serverErrorValidator('installments'), this.minimumPerInstallmentValidator()])
  });

  readonly formValue = toSignal(this.form.valueChanges, { initialValue: this.form.getRawValue() });

  readonly selectedMerchant = computed<Merchant | undefined>(() =>
    this.merchants().find((merchant) => merchant.id === this.formValue().merchantId)
  );

  readonly normalizedAmount = computed(() => normalizeAmount(this.formValue().amount ?? '', this.language.active()));

  readonly installmentCount = computed(() => this.formValue().installments ?? 1);

  /**
   * Preview of the SPEC-016 split for every option (D-017-06); `null` while the amount is not valid. It is a preview:
   * the result screen shows the rows of the API.
   */
  readonly previews = computed<Map<number, InstallmentPreview> | null>(() => {
    const amount = this.normalizedAmount();
    if (!amount || !this.amountPositive(amount)) {
      return null;
    }
    const previews = new Map<number, InstallmentPreview>();
    for (const count of this.options) {
      if (!meetsInstallmentMinimum(amount, count)) {
        continue;
      }
      const rows = splitInstallments(amount, count);
      previews.set(count, { count, share: rows[0], last: rows[count - 1], lastDiffers: rows[0] !== rows[count - 1] });
    }
    return previews;
  });

  readonly selectedPreview = computed(() => this.previews()?.get(this.installmentCount()) ?? null);

  /** Smallest amount accepted with the chosen number of installments (for the error message). */
  readonly installmentMinimumAmount = computed(() => installmentMinimum(this.installmentCount()));

  private readonly validityTick = signal(0);

  readonly canContinue = computed(() => {
    this.validityTick();
    this.formValue();
    return this.form.valid && !!this.selectedMerchant() && !!this.normalizedAmount();
  });

  private readonly merchantSelect = viewChild<MatSelect>('merchantSelect');
  private readonly amountInput = viewChild<ElementRef<HTMLInputElement>>('amountInput');
  private readonly installmentsGroup = viewChild<ElementRef<HTMLElement>>('installmentsGroup');
  private readonly confirmHeading = viewChild<ElementRef<HTMLElement>>('confirmHeading');
  private readonly resultHeading = viewChild<ElementRef<HTMLElement>>('resultHeading');

  constructor() {
    revalidateOnLanguageChange(() => this.language.active(), this.form.controls.amount);
    this.form.valueChanges.pipe(takeUntilDestroyed(inject(DestroyRef))).subscribe(() => this.onInputsChanged());
    this.load();
  }

  load(): void {
    this.loadState.set('loading');
    forkJoin({ card: this.cards.loadCard(), merchants: this.cards.merchants() }).subscribe({
      next: ({ card, merchants }) => {
        if (!card) {
          this.router.navigate(['/cards']);
          return;
        }
        this.card.set(card);
        this.merchants.set(merchants);
        this.loadState.set(card.status === 'BLOCKED' ? 'blocked' : 'ready');
        this.revalidate();
      },
      error: (error: HttpErrorResponse) => {
        this.loadError.set(keyForProblemDetail(error.error as ProblemDetail | undefined));
        this.loadState.set('error');
      }
    });
  }

  private amountPositive(amount: string): boolean {
    return compareAmounts(amount, '0.00') > 0;
  }

  /** The amount is above the available credit of the card (cents comparison). */
  private availableCreditValidator(): ValidatorFn {
    return (control: AbstractControl): ValidationErrors | null => {
      const amount = normalizeAmount(control.value, this.language.active());
      const card = this.card();
      return amount && card && compareAmounts(amount, card.availableCredit) > 0 ? { exceedsCredit: true } : null;
    };
  }

  /** With `n > 1`, `amount >= n × 1.00` (mirrors 422 AMOUNT_TOO_LOW_FOR_INSTALLMENTS). */
  private minimumPerInstallmentValidator(): ValidatorFn {
    return (control: AbstractControl): ValidationErrors | null => {
      const count = Number(control.value);
      const amount = normalizeAmount(this.form?.controls.amount.value, this.language.active());
      return amount && count > 1 && !meetsInstallmentMinimum(amount, count) ? { minPerInstallment: true } : null;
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
    // Errors of a rejected POST belong to the old inputs: validators run again and clear them.
    this.fieldErrors.set({});
    this.revalidate();
    this.returnReason.set(null);
    this.submitError.set(null);
  }

  private flagField(field: FieldName, key: string): void {
    const control: AbstractControl = this.form.controls[field];
    this.fieldErrors.update((errors) => ({ ...errors, [field]: key }));
    control.updateValueAndValidity({ emitEvent: false });
    control.markAsTouched();
    this.validityTick.update((n) => n + 1);
  }

  /** Server-side message key of a field control, if any. */
  serverError(field: FieldName): string | null {
    const error = this.form.controls[field].errors?.['server'];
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
    const amount = this.normalizedAmount();
    if (!this.canContinue() || !amount) {
      this.step.set('form');
      return;
    }

    this.submitError.set(null);
    this.ambiguousSubmit.set(false);
    this.submitting.set(true);

    const raw = this.form.getRawValue();
    this.cards.createPurchase({ merchantId: raw.merchantId, amount, installments: raw.installments }).subscribe({
      next: (response) => {
        this.submitting.set(false);
        const body = response.body;
        if (body) {
          this.submitted = true;
          this.result.set(body);
          this.step.set('result');
          afterNextRender(() => this.resultHeading()?.nativeElement.focus(), { injector: this.injector });
        } else {
          this.ambiguousSubmit.set(true);
          this.submitError.set(AMBIGUOUS_PURCHASE_KEY);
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
          this.submitError.set(AMBIGUOUS_PURCHASE_KEY);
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
    if (code === 'CARD_BLOCKED') {
      // The card was blocked since the page loaded: show the banner and reload the figures.
      this.announceBlocked.set(true);
      this.loadState.set('blocked');
      this.cards.loadCard().subscribe({ next: (card) => this.card.set(card ?? this.card()) });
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

    if (!target) {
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
          case 'merchantId':
            this.merchantSelect()?.focus();
            break;
          case 'amount':
            this.amountInput()?.nativeElement.focus();
            break;
          case 'installments':
            this.installmentsGroup()?.nativeElement.querySelector<HTMLElement>('input:checked, input')?.focus();
            break;
        }
      },
      { injector: this.injector }
    );
  }

  /** "Another purchase": an empty form, with the card reloaded (the available credit changed). */
  another(): void {
    this.submitted = false;
    this.result.set(null);
    this.fieldErrors.set({});
    this.form.reset({ merchantId: '', amount: '', installments: 1 });
    this.step.set('form');
    this.cards.loadCard().subscribe({
      next: (card) => {
        if (card) {
          this.card.set(card);
          this.loadState.set(card.status === 'BLOCKED' ? 'blocked' : 'ready');
          this.revalidate();
        }
      }
    });
  }
}
