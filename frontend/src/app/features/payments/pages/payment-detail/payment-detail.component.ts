import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { TranslocoPipe } from '@jsverse/transloco';
import { Subscription } from 'rxjs';
import { AccountType, PAYMENT_IN_PROGRESS_STATES, PaymentResponse, ProblemDetail } from '../../../../core/api/models';
import { TranslationRef, keyForPaymentFailureReason, keyForProblemDetail } from '../../../../core/errors/error-messages';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { PaymentStatusChipComponent } from '../../../../shared/components/payment-status-chip/payment-status-chip.component';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { DateTimePipe } from '../../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { ACCOUNT_TYPE_KEYS } from '../../../accounts/account-labels';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { categoryKey } from '../../biller-helpers';
import { PaymentsService } from '../../services/payments.service';

type ViewState = 'loading' | 'loaded' | 'notFound' | 'error';

@Component({
  selector: 'app-payment-detail',
  standalone: true,
  imports: [
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatIconModule,
    MatProgressSpinnerModule,
    AccountNumberPipe,
    DateTimePipe,
    MoneyPipe,
    TranslocoPipe,
    EmptyStateComponent,
    PaymentStatusChipComponent
  ],
  templateUrl: './payment-detail.component.html',
  styleUrl: './payment-detail.component.scss'
})
export class PaymentDetailComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly payments = inject(PaymentsService);
  private readonly accountsService = inject(AccountsService);
  private readonly destroyRef = inject(DestroyRef);

  readonly paymentId = this.route.snapshot.paramMap.get('id') ?? '';

  readonly payment = signal<PaymentResponse | null>(null);
  readonly state = signal<ViewState>('loading');
  /** Translation key of the load error. */
  readonly errorMessage = signal<string | null>(null);
  /** True while the status is being polled (drives the spinner). */
  readonly polling = signal(false);
  /** Translation key of the non-blocking error shown when polling fails after the payment was already loaded. */
  readonly pollError = signal<string | null>(null);
  readonly accountType = signal<AccountType | null>(null);
  /** Translation key of the biller's category; best effort, `null` when the catalog can't be read. */
  readonly category = signal<string | null>(null);

  readonly typeKeys = ACCOUNT_TYPE_KEYS;

  readonly inProgress = computed(() => {
    const payment = this.payment();
    return !!payment && (PAYMENT_IN_PROGRESS_STATES as readonly string[]).includes(payment.status);
  });

  /** Polling ended (30 s) and the payment is still PENDING. */
  readonly timedOut = computed(() => this.state() === 'loaded' && !this.polling() && this.inProgress() && !this.pollError());

  readonly canRefresh = computed(() => this.state() === 'loaded' && !this.polling() && this.inProgress() && !this.pollError());

  private subscription: Subscription | null = null;

  get failure(): TranslationRef {
    return keyForPaymentFailureReason(this.payment()?.failureReason);
  }

  ngOnInit(): void {
    this.destroyRef.onDestroy(() => this.stopPolling());
    this.startPolling();
  }

  /** (Re)starts the polling; keeps an already loaded payment on screen while it runs. */
  startPolling(): void {
    this.stopPolling();
    if (!this.payment()) {
      this.state.set('loading');
    }
    this.pollError.set(null);
    this.polling.set(true);

    this.subscription = this.payments.pollWhileInProgress(this.paymentId).subscribe({
      next: (payment) => {
        const first = this.payment() === null;
        this.payment.set(payment);
        this.state.set('loaded');
        if (first) {
          this.loadExtras(payment);
        }
      },
      error: (error: HttpErrorResponse) => {
        this.polling.set(false);
        const problem = error.error as ProblemDetail | undefined;
        if (!this.payment() && problem?.errorCode === 'PAYMENT_NOT_FOUND') {
          this.state.set('notFound');
          return;
        }
        const message = keyForProblemDetail(problem);
        if (this.payment()) {
          this.pollError.set(message);
        } else {
          this.errorMessage.set(message);
          this.state.set('error');
        }
      },
      complete: () => this.polling.set(false)
    });
  }

  /** Best effort: the payment has the account number and the biller id only; type and category come from other APIs. */
  private loadExtras(payment: PaymentResponse): void {
    this.accountsService.list().subscribe({
      next: (accounts) => this.accountType.set(accounts.find((a) => a.accountNumber === payment.accountNumber)?.type ?? null),
      error: () => this.accountType.set(null)
    });
    this.payments.billers().subscribe({
      next: (billers) => {
        const biller = billers.find((b) => b.id === payment.billerId);
        this.category.set(biller ? categoryKey(biller.category) : null);
      },
      error: () => this.category.set(null)
    });
  }

  private stopPolling(): void {
    this.subscription?.unsubscribe();
    this.subscription = null;
  }
}
