import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { TranslocoPipe } from '@jsverse/transloco';
import { Subscription } from 'rxjs';
import { AccountType, LoanResponse, ProblemDetail } from '../../../../core/api/models';
import { TranslationRef, keyForLoanFailureReason, keyForProblemDetail } from '../../../../core/errors/error-messages';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { LoanScheduleComponent } from '../../../../shared/components/loan-schedule/loan-schedule.component';
import { LoanStatusChipComponent } from '../../../../shared/components/loan-status-chip/loan-status-chip.component';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { DateTimePipe } from '../../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { RatePipe } from '../../../../shared/pipes/rate.pipe';
import { ACCOUNT_TYPE_KEYS } from '../../../accounts/account-labels';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { showsProgress } from '../../loan-helpers';
import { LoansService, isLoanInProgress } from '../../services/loans.service';

type ViewState = 'loading' | 'loaded' | 'notFound' | 'error';

@Component({
  selector: 'app-loan-detail',
  standalone: true,
  imports: [
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatIconModule,
    MatProgressBarModule,
    MatProgressSpinnerModule,
    AccountNumberPipe,
    DateTimePipe,
    MoneyPipe,
    RatePipe,
    TranslocoPipe,
    EmptyStateComponent,
    LoanScheduleComponent,
    LoanStatusChipComponent
  ],
  templateUrl: './loan-detail.component.html',
  styleUrl: './loan-detail.component.scss'
})
export class LoanDetailComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly loans = inject(LoansService);
  private readonly accountsService = inject(AccountsService);
  private readonly destroyRef = inject(DestroyRef);

  readonly loanId = this.route.snapshot.paramMap.get('id') ?? '';

  readonly loan = signal<LoanResponse | null>(null);
  readonly state = signal<ViewState>('loading');
  /** Translation key of the load error. */
  readonly errorMessage = signal<string | null>(null);
  /** True while the loan is being polled (drives the spinner). */
  readonly polling = signal(false);
  /** Translation key of the non-blocking error shown when polling fails after the loan was already loaded. */
  readonly pollError = signal<string | null>(null);
  readonly accountType = signal<AccountType | null>(null);

  readonly typeKeys = ACCOUNT_TYPE_KEYS;

  readonly inProgress = computed(() => {
    const loan = this.loan();
    return !!loan && isLoanInProgress(loan);
  });

  /** Progress, outstanding principal and next installment only in ACTIVE / PAID_OFF / REQUIRES_ATTENTION (D-015-03). */
  readonly withProgress = computed(() => {
    const loan = this.loan();
    return !!loan && showsProgress(loan.status);
  });

  readonly progressPercent = computed(() => {
    const loan = this.loan();
    return loan && loan.termMonths > 0 ? (loan.paidInstallments / loan.termMonths) * 100 : 0;
  });

  /** Polling ended (30 s) and the loan is still changing. */
  readonly timedOut = computed(() => this.state() === 'loaded' && !this.polling() && this.inProgress() && !this.pollError());

  private subscription: Subscription | null = null;

  get failure(): TranslationRef {
    return keyForLoanFailureReason(this.loan()?.failureReason);
  }

  /** The reason the next installment could not be debited, when the API gives one. */
  get overdueReason(): TranslationRef | null {
    const reason = this.loan()?.nextInstallment?.lastFailureReason;
    return reason ? keyForLoanFailureReason(reason) : null;
  }

  ngOnInit(): void {
    this.destroyRef.onDestroy(() => this.stopPolling());
    this.startPolling();
  }

  /** (Re)starts the polling; keeps an already loaded loan on screen while it runs. */
  startPolling(): void {
    this.stopPolling();
    if (!this.loan()) {
      this.state.set('loading');
    }
    this.pollError.set(null);
    this.polling.set(true);

    this.subscription = this.loans.pollWhileInProgress(this.loanId).subscribe({
      next: (loan) => {
        const first = this.loan() === null;
        this.loan.set(loan);
        this.state.set('loaded');
        if (first) {
          this.loadAccountType(loan);
        }
      },
      error: (error: HttpErrorResponse) => {
        this.polling.set(false);
        const problem = error.error as ProblemDetail | undefined;
        if (!this.loan() && problem?.errorCode === 'LOAN_NOT_FOUND') {
          this.state.set('notFound');
          return;
        }
        const message = keyForProblemDetail(problem);
        if (this.loan()) {
          this.pollError.set(message);
        } else {
          this.errorMessage.set(message);
          this.state.set('error');
        }
      },
      complete: () => this.polling.set(false)
    });
  }

  /** Best effort: the loan has the account number only; the type comes from the accounts API. */
  private loadAccountType(loan: LoanResponse): void {
    this.accountsService.list().subscribe({
      next: (accounts) => this.accountType.set(accounts.find((a) => a.accountNumber === loan.accountNumber)?.type ?? null),
      error: () => this.accountType.set(null)
    });
  }

  private stopPolling(): void {
    this.subscription?.unsubscribe();
    this.subscription = null;
  }
}
