import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { TranslocoPipe } from '@jsverse/transloco';
import { Subscription } from 'rxjs';
import {
  AccountType,
  FIXED_DEPOSIT_IN_PROGRESS_STATES,
  FixedDepositResponse,
  ProblemDetail
} from '../../../../core/api/models';
import { TranslationRef, keyForFixedDepositFailureReason, keyForProblemDetail } from '../../../../core/errors/error-messages';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { FixedDepositStatusChipComponent } from '../../../../shared/components/fixed-deposit-status-chip/fixed-deposit-status-chip.component';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { DateTimePipe } from '../../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { RatePipe } from '../../../../shared/pipes/rate.pipe';
import { ACCOUNT_TYPE_KEYS } from '../../../accounts/account-labels';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { FixedDepositsService } from '../../services/fixed-deposits.service';

type ViewState = 'loading' | 'loaded' | 'notFound' | 'error';

@Component({
  selector: 'app-fixed-deposit-detail',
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
    RatePipe,
    TranslocoPipe,
    EmptyStateComponent,
    FixedDepositStatusChipComponent
  ],
  templateUrl: './fixed-deposit-detail.component.html',
  styleUrl: './fixed-deposit-detail.component.scss'
})
export class FixedDepositDetailComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly fixedDeposits = inject(FixedDepositsService);
  private readonly accountsService = inject(AccountsService);
  private readonly destroyRef = inject(DestroyRef);

  readonly depositId = this.route.snapshot.paramMap.get('id') ?? '';

  readonly deposit = signal<FixedDepositResponse | null>(null);
  readonly state = signal<ViewState>('loading');
  /** Translation key of the load error. */
  readonly errorMessage = signal<string | null>(null);
  /** True while the status is being polled (drives the spinner). */
  readonly polling = signal(false);
  /** Translation key of the non-blocking error shown when polling fails after the deposit was already loaded. */
  readonly pollError = signal<string | null>(null);
  readonly accountType = signal<AccountType | null>(null);

  readonly typeKeys = ACCOUNT_TYPE_KEYS;

  readonly inProgress = computed(() => {
    const deposit = this.deposit();
    return !!deposit && (FIXED_DEPOSIT_IN_PROGRESS_STATES as readonly string[]).includes(deposit.status);
  });

  /** Polling ended (30 s) and the deposit is still PENDING / MATURING. */
  readonly timedOut = computed(
    () => this.state() === 'loaded' && !this.polling() && this.inProgress() && !this.pollError()
  );

  /** "Actualizar": ACTIVE is not polled (maturity can be days away) and a timed out poll can be resumed. */
  readonly canRefresh = computed(
    () => this.state() === 'loaded' && !this.polling() && (this.inProgress() || this.deposit()?.status === 'ACTIVE')
  );

  private subscription: Subscription | null = null;

  get failure(): TranslationRef {
    return keyForFixedDepositFailureReason(this.deposit()?.failureReason);
  }

  ngOnInit(): void {
    this.destroyRef.onDestroy(() => this.stopPolling());
    this.startPolling();
  }

  /** (Re)starts the polling; keeps an already loaded deposit on screen while it runs. */
  startPolling(): void {
    this.stopPolling();
    if (!this.deposit()) {
      this.state.set('loading');
    }
    this.pollError.set(null);
    this.polling.set(true);

    this.subscription = this.fixedDeposits.pollWhileInProgress(this.depositId).subscribe({
      next: (deposit) => {
        const first = this.deposit() === null;
        this.deposit.set(deposit);
        this.state.set('loaded');
        if (first) {
          this.loadAccountType(deposit.accountNumber);
        }
      },
      error: (error: HttpErrorResponse) => {
        this.polling.set(false);
        const problem = error.error as ProblemDetail | undefined;
        if (!this.deposit() && problem?.errorCode === 'FIXED_DEPOSIT_NOT_FOUND') {
          this.state.set('notFound');
          return;
        }
        const message = keyForProblemDetail(problem);
        if (this.deposit()) {
          this.pollError.set(message);
        } else {
          this.errorMessage.set(message);
          this.state.set('error');
        }
      },
      complete: () => this.polling.set(false)
    });
  }

  /** Best effort: the deposit only has the account number; the type comes from the user's accounts. */
  private loadAccountType(accountNumber: string): void {
    this.accountsService.list().subscribe({
      next: (accounts) => this.accountType.set(accounts.find((a) => a.accountNumber === accountNumber)?.type ?? null),
      error: () => this.accountType.set(null)
    });
  }

  private stopPolling(): void {
    this.subscription?.unsubscribe();
    this.subscription = null;
  }
}
