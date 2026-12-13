import { HttpErrorResponse } from '@angular/common/http';
import { BreakpointObserver } from '@angular/cdk/layout';
import { Component, DestroyRef, ElementRef, Injector, afterNextRender, computed, inject, signal, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { MatSnackBar } from '@angular/material/snack-bar';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, ValidatorFn, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatSelect, MatSelectModule } from '@angular/material/select';
import { MatStepper, MatStepperModule } from '@angular/material/stepper';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';
import { AccountResponse, ProblemDetail } from '../../../../core/api/models';
import { isAmbiguousFailure, keyForFieldError, keyForProblemDetail } from '../../../../core/errors/error-messages';
import { LanguageService } from '../../../../core/i18n/language.service';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { amountFormatValidator, amountGreaterThanZeroValidator, amountMaxValidator, normalizeAmount, revalidateOnLanguageChange } from '../../../../shared/validators/amount.validator';
import { ACCOUNT_TYPE_KEYS } from '../../../accounts/account-labels';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { TransfersService } from '../../services/transfers.service';

const MAX_AMOUNT = 1_000_000;

/** Max animation frames to wait for a step's content to become visible before giving up on moving focus. */
const MAX_FOCUS_FRAMES = 60;

type StepOneTarget = 'amount' | 'description' | 'destination' | 'source';
type FocusTarget = StepOneTarget | 'confirm';

/** Translation key of the message shown when the POST outcome is unknown (network error, 503, 504): the transfer may exist. */
export const AMBIGUOUS_SUBMIT_KEY = 'transfers.new.ambiguousSubmit';

/** A translation key plus an optional extra sentence (key) appended to it. */
export interface MessageRef {
  key: string;
  hint?: string;
}

/** True when the element is rendered and not hidden by the stepper (inactive steps use visibility: hidden). */
export function isFocusableNow(element: HTMLElement): boolean {
  if (!element.isConnected || element.getClientRects().length === 0) {
    return false;
  }
  return getComputedStyle(element).visibility !== 'hidden';
}

const FIELD_TARGETS: Record<string, StepOneTarget> = {
  sourceAccountNumber: 'source',
  destinationAccountNumber: 'destination',
  amount: 'amount',
  description: 'description'
};

/** Destination must differ from the source account (client-side twin of the backend SAME_ACCOUNT rule). */
function differentFromSourceValidator(): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const source = control.parent?.get('sourceAccountNumber')?.value as string | undefined;
    const destination = control.value as string | null;
    return source && destination && source === destination ? { sameAccount: true } : null;
  };
}

@Component({
  selector: 'app-new-transfer',
  standalone: true,
  imports: [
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
    MatStepperModule,
    AccountNumberPipe,
    MoneyPipe,
    TranslocoPipe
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
  private readonly injector = inject(Injector);
  private readonly language = inject(LanguageService);
  private readonly transloco = inject(TranslocoService);
  private readonly money = new MoneyPipe();

  readonly accounts = signal<AccountResponse[]>([]);
  readonly loadingAccounts = signal(true);
  /** Translation key of the accounts load error. */
  readonly loadError = signal<string | null>(null);
  readonly submitting = signal(false);
  /** Set once the POST was accepted: the button stays disabled until navigation, never re-enabled (no double submit). */
  private submitted = false;
  /** True when the outcome of the POST is unknown, so the user is pointed to the transfers list. */
  readonly ambiguousSubmit = signal(false);
  readonly generalError = signal<MessageRef | null>(null);
  readonly isCompact = toSignal(
    inject(BreakpointObserver).observe('(max-width: 480px)').pipe(map((state) => state.matches)),
    { initialValue: false }
  );

  /** Why the user was sent back to step 1 (shown in a role="alert" region inside step 1). */
  readonly returnReason = signal<MessageRef | null>(null);

  private readonly stepper = viewChild<MatStepper>('stepper');
  private readonly destinationInput = viewChild<ElementRef<HTMLInputElement>>('destinationInput');
  private readonly amountInput = viewChild<ElementRef<HTMLInputElement>>('amountInput');
  private readonly descriptionInput = viewChild<ElementRef<HTMLInputElement>>('descriptionInput');
  private readonly sourceSelect = viewChild<MatSelect>('sourceSelect');
  private readonly confirmHeading = viewChild<ElementRef<HTMLElement>>('confirmHeading');
  private pendingFocus: FocusTarget | null = null;
  private pendingReturnReason: MessageRef | null = null;
  private fallbackTimer: ReturnType<typeof setTimeout> | null = null;
  private focusFrame: number | null = null;

  readonly form = this.fb.nonNullable.group({
    sourceAccountNumber: ['', Validators.required],
    destinationAccountNumber: ['', [Validators.required, Validators.pattern(/^\d{10}$/), differentFromSourceValidator()]],
    amount: ['', [Validators.required, amountFormatValidator(() => this.language.active()), amountGreaterThanZeroValidator(() => this.language.active()), amountMaxValidator(MAX_AMOUNT, () => this.language.active())]],
    description: ['', [Validators.maxLength(140)]]
  });

  readonly typeKeys = ACCOUNT_TYPE_KEYS;

  // Reactive-form values are not signals: bridge them so computed() values stay in sync.
  readonly formValue = toSignal(this.form.valueChanges, { initialValue: this.form.getRawValue() });

  readonly selectedSource = computed<AccountResponse | undefined>(() => {
    const sourceNumber = this.formValue().sourceAccountNumber;
    return this.accounts().find((account) => account.accountNumber === sourceNumber);
  });

  readonly normalizedAmount = computed(() => normalizeAmount(this.formValue().amount ?? '', this.language.active()));

  readonly confirmLabel = computed(() => {
    const amount = this.normalizedAmount();
    const source = this.selectedSource();
    // Reads the language so the label is recomputed when it changes.
    this.language.active();
    return amount && source
      ? this.transloco.translate('transfers.confirm.button', { amount: this.money.transform(amount, source.currency) })
      : this.transloco.translate('transfers.confirm.buttonShort');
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
    revalidateOnLanguageChange(() => this.language.active(), this.form.controls.amount);
    // A change in the source account re-evaluates the "same account" rule on the destination.
    this.form.controls.sourceAccountNumber.valueChanges.subscribe(() => {
      this.form.controls.destinationAccountNumber.updateValueAndValidity({ emitEvent: false });
    });
    // Any edit invalidates a previous server-side rejection (control errors are recomputed on change).
    this.form.valueChanges.subscribe(() => {
      this.generalError.set(null);
      this.returnReason.set(null);
    });

    inject(DestroyRef).onDestroy(() => this.cancelPendingFocus());

    this.accountsService.list().subscribe({
      next: (accounts) => {
        this.accounts.set(accounts);
        this.loadingAccounts.set(false);
      },
      error: (error: HttpErrorResponse) => {
        const problem = error.error as ProblemDetail | undefined;
        this.loadError.set(keyForProblemDetail(problem));
        this.loadingAccounts.set(false);
      }
    });
  }

  /** Strips whitespace typed or pasted into the destination ("3644 853 290" -> "3644853290"). */
  onDestinationInput(event: Event): void {
    const input = event.target as HTMLInputElement;
    const cleaned = input.value.replace(/\s+/g, '');
    if (cleaned !== input.value) {
      input.value = cleaned;
    }
    this.form.controls.destinationAccountNumber.setValue(cleaned);
  }

  onStepChange(index: number): void {
    if (index === 1) {
      this.returnReason.set(null);
      this.scheduleFocus('confirm');
    } else if (this.pendingFocus === 'confirm') {
      // Went back before the confirmation step finished animating: don't pull focus into a hidden step.
      this.cancelPendingFocus();
      this.pendingFocus = null;
    }
  }

  /** Stepper `animationDone`: the selected step's content is now visible, so focus can move into it. */
  onAnimationDone(): void {
    if (this.pendingFocus) {
      // Never focus synchronously inside the animation callback (NG0100 on mat-focused): wait for the render.
      afterNextRender(() => this.focusPendingTarget(), { injector: this.injector });
    }
  }

  private scheduleFocus(target: FocusTarget): void {
    this.cancelPendingFocus();
    this.pendingFocus = target;
    // Fallback in case the animation event does not fire (e.g. reduced motion / no animations).
    this.fallbackTimer = setTimeout(() => this.focusPendingTarget(), 450);
  }

  private cancelPendingFocus(): void {
    if (this.fallbackTimer !== null) {
      clearTimeout(this.fallbackTimer);
      this.fallbackTimer = null;
    }
    if (this.focusFrame !== null) {
      cancelAnimationFrame(this.focusFrame);
      this.focusFrame = null;
    }
  }

  /** Moves focus to the pending target as soon as it is visible; retries on the next frames while it is still hidden. */
  private focusPendingTarget(attempt = 0): void {
    const target = this.pendingFocus;
    if (!target) {
      return;
    }
    this.cancelPendingFocus();
    const element = this.focusElementFor(target);
    if (element && isFocusableNow(element)) {
      this.pendingFocus = null;
      if (target !== 'confirm' && this.pendingReturnReason) {
        // Inserted only now that step 1 is visible, so screen readers announce it.
        this.returnReason.set(this.pendingReturnReason);
        this.pendingReturnReason = null;
      }
      if (target === 'source') {
        this.sourceSelect()?.focus();
      } else {
        element.focus();
      }
      return;
    }
    if (attempt < MAX_FOCUS_FRAMES) {
      this.focusFrame = requestAnimationFrame(() => {
        this.focusFrame = null;
        this.focusPendingTarget(attempt + 1);
      });
    } else {
      this.pendingFocus = null;
    }
  }

  private focusElementFor(target: FocusTarget): HTMLElement | undefined {
    switch (target) {
      case 'confirm':
        return this.confirmHeading()?.nativeElement;
      case 'destination':
        return this.destinationInput()?.nativeElement;
      case 'amount':
        return this.amountInput()?.nativeElement;
      case 'description':
        return this.descriptionInput()?.nativeElement;
      case 'source':
        return this.sourceSelect()?._elementRef.nativeElement as HTMLElement | undefined;
    }
  }

  isStepOneValid(): boolean {
    return this.form.controls.sourceAccountNumber.valid
      && this.form.controls.destinationAccountNumber.valid
      && this.form.controls.amount.valid
      && this.form.controls.description.valid;
  }

  confirm(): void {
    if (this.submitting() || this.submitted) {
      return;
    }

    const amount = this.normalizedAmount();
    if (!this.isStepOneValid() || !amount) {
      this.form.markAllAsTouched();
      this.generalError.set({ key: 'transfers.new.incomplete' });
      return;
    }

    this.generalError.set(null);
    this.ambiguousSubmit.set(false);
    this.submitting.set(true);

    const { sourceAccountNumber, destinationAccountNumber, description } = this.form.getRawValue();

    this.transfersService.create({
      sourceAccountNumber,
      destinationAccountNumber,
      amount,
      description: description || undefined
    }).subscribe({
      next: (response) => {
        const body = response.body;
        if (body) {
          // Stay disabled: the status screen is a lazy chunk and a second POST would move money twice.
          this.submitted = true;
          this.snackBar.open(this.transloco.translate('transfers.new.sent'), this.transloco.translate('common.actions.close'), {
            duration: 4000,
            politeness: 'polite'
          });
          this.router.navigate(['/transfers', body.id]);
        } else {
          this.submitting.set(false);
          this.ambiguousSubmit.set(true);
          this.generalError.set({ key: AMBIGUOUS_SUBMIT_KEY });
        }
      },
      error: (error: HttpErrorResponse) => {
        this.submitting.set(false);
        if (isAmbiguousFailure(error.status)) {
          this.ambiguousSubmit.set(true);
          this.generalError.set({ key: AMBIGUOUS_SUBMIT_KEY });
          return;
        }
        const problem = error.error as ProblemDetail | undefined;
        this.applyServerError(problem);
      }
    });
  }

  private applyServerError(problem: ProblemDetail | undefined): void {
    let goBackTo: StepOneTarget | null = null;

    if (problem?.errors?.length) {
      for (const fieldError of problem.errors) {
        const control = this.form.get(fieldError.field);
        if (control) {
          // Backend text is English Bean Validation: show our own translated message per field (a key).
          control.setErrors({ ...control.errors, server: keyForFieldError(fieldError.field) });
          control.markAsTouched();
          goBackTo ??= FIELD_TARGETS[fieldError.field] ?? 'source';
        }
      }
      if (goBackTo) {
        const key = keyForProblemDetail(problem);
        this.generalError.set({ key, hint: 'transfers.new.fixFieldsPrevious' });
        this.returnToStepOne(goBackTo, { key, hint: 'transfers.new.fixFields' });
        return;
      }
    }

    const code = problem?.errorCode;
    const message = keyForProblemDetail(problem);

    if (code === 'ACCOUNT_NOT_FOUND') {
      this.flagControl('sourceAccountNumber', message, 'source');
      return;
    }

    if (code === 'DESTINATION_NOT_FOUND' || code === 'SAME_ACCOUNT' || code === 'CURRENCY_MISMATCH') {
      this.flagControl('destinationAccountNumber', message, 'destination');
      return;
    }

    this.generalError.set({ key: message });
  }

  /** Marks the field with the server message and goes back to step 1 so the user can fix it. */
  private flagControl(name: 'sourceAccountNumber' | 'destinationAccountNumber', message: string, target: StepOneTarget): void {
    const control = this.form.controls[name];
    control.setErrors({ ...control.errors, server: message });
    control.markAsTouched();
    this.generalError.set({ key: message });
    this.returnToStepOne(target, { key: message });
  }

  /**
   * Goes back to step 1 and, once its content is visible (after the stepper animation), shows why in a
   * role="alert" region and moves keyboard focus to the field that has to be fixed.
   */
  private returnToStepOne(target: StepOneTarget, reason: MessageRef): void {
    this.pendingReturnReason = reason;
    this.scheduleFocus(target);
    this.stepper()?.previous();
  }
}
