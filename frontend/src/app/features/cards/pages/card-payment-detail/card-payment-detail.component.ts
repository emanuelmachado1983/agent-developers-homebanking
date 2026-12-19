import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { TranslocoPipe } from '@jsverse/transloco';
import { Subscription } from 'rxjs';
import { AccountType, CARD_PAYMENT_IN_PROGRESS_STATES, CardPaymentResponse, ProblemDetail } from '../../../../core/api/models';
import { TranslationRef, keyForPaymentFailureReason, keyForProblemDetail } from '../../../../core/errors/error-messages';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { DateTimePipe } from '../../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { ACCOUNT_TYPE_KEYS } from '../../../accounts/account-labels';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { CardPaymentStatusChipComponent } from '../../components/card-payment-status-chip.component';
import { CardsService, NoCardError } from '../../services/cards.service';

type ViewState = 'loading' | 'loaded' | 'notFound' | 'error';

@Component({
  selector: 'app-card-payment-detail',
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
    CardPaymentStatusChipComponent
  ],
  templateUrl: './card-payment-detail.component.html',
  styleUrl: './card-payment-detail.component.scss'
})
export class CardPaymentDetailComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly cards = inject(CardsService);
  private readonly accountsService = inject(AccountsService);
  private readonly destroyRef = inject(DestroyRef);

  readonly paymentId = this.route.snapshot.paramMap.get('id') ?? '';

  readonly payment = signal<CardPaymentResponse | null>(null);
  readonly state = signal<ViewState>('loading');
  readonly errorMessage = signal<string | null>(null);
  /** True while the status is being polled (drives the spinner). */
  readonly polling = signal(false);
  /** Translation key of the non-blocking error shown when polling fails after the payment was already loaded. */
  readonly pollError = signal<string | null>(null);
  readonly accountType = signal<AccountType | null>(null);
  /** The card was BLOCKED when the user came here and is ACTIVE again now that the payment completed. */
  readonly unblocked = signal(false);

  readonly typeKeys = ACCOUNT_TYPE_KEYS;

  private readonly wasBlocked = this.cards.knownStatus() === 'BLOCKED';
  private subscription: Subscription | null = null;

  readonly inProgress = computed(() => {
    const payment = this.payment();
    return !!payment && (CARD_PAYMENT_IN_PROGRESS_STATES as readonly string[]).includes(payment.status);
  });

  /** Polling ended (30 s) and the payment is still PENDING. */
  readonly timedOut = computed(() => this.state() === 'loaded' && !this.polling() && this.inProgress() && !this.pollError());
  readonly canRefresh = computed(() => this.timedOut());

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

    this.subscription = this.cards.pollWhileInProgress(this.paymentId).subscribe({
      next: (payment) => {
        const first = this.payment() === null;
        const previous = this.payment()?.status;
        this.payment.set(payment);
        this.state.set('loaded');
        if (first) {
          this.loadAccountType(payment);
        }
        if (payment.status === 'COMPLETED' && previous !== 'COMPLETED') {
          this.checkUnblocked();
        }
      },
      error: (error: HttpErrorResponse | NoCardError) => {
        this.polling.set(false);
        if (error instanceof NoCardError) {
          this.router.navigate(['/cards']);
          return;
        }
        const problem = error.error as ProblemDetail | undefined;
        if (!this.payment() && problem?.errorCode === 'CARD_PAYMENT_NOT_FOUND') {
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

  /** Best effort: the payment has the account number only; the type comes from the accounts API. */
  private loadAccountType(payment: CardPaymentResponse): void {
    this.accountsService.list().subscribe({
      next: (accounts) => this.accountType.set(accounts.find((a) => a.accountNumber === payment.accountNumber)?.type ?? null),
      error: () => this.accountType.set(null)
    });
  }

  /** Best effort: reads the card again to tell the user that a blocked card can be used again. */
  private checkUnblocked(): void {
    if (!this.wasBlocked) {
      return;
    }
    this.cards.loadCard().subscribe({
      next: (card) => this.unblocked.set(card?.status === 'ACTIVE'),
      error: () => this.unblocked.set(false)
    });
  }

  private stopPolling(): void {
    this.subscription?.unsubscribe();
    this.subscription = null;
  }
}
