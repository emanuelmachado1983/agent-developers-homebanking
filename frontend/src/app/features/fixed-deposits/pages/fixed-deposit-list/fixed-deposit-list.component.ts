import { HttpErrorResponse } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorIntl, MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { TranslocoPipe } from '@jsverse/transloco';
import { AccountType, FixedDepositResponse, ProblemDetail } from '../../../../core/api/models';
import { keyForProblemDetail } from '../../../../core/errors/error-messages';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../../shared/components/error-state/error-state.component';
import { FixedDepositStatusChipComponent } from '../../../../shared/components/fixed-deposit-status-chip/fixed-deposit-status-chip.component';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { DateTimePipe } from '../../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { RatePipe } from '../../../../shared/pipes/rate.pipe';
import { ACCOUNT_TYPE_KEYS } from '../../../accounts/account-labels';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { FixedDepositsPaginatorIntl } from '../../fixed-deposits-paginator-intl';
import { FixedDepositsService } from '../../services/fixed-deposits.service';

type ViewState = 'loading' | 'loaded' | 'empty' | 'error';

/** Page sizes offered (SPEC-011: 20 / 50 / 100). */
export const FIXED_DEPOSIT_PAGE_SIZES = [20, 50, 100];

@Component({
  selector: 'app-fixed-deposit-list',
  standalone: true,
  imports: [
    NgTemplateOutlet,
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatIconModule,
    MatPaginatorModule,
    MatProgressBarModule,
    MatTableModule,
    AccountNumberPipe,
    MoneyPipe,
    RatePipe,
    DateTimePipe,
    TranslocoPipe,
    EmptyStateComponent,
    ErrorStateComponent,
    FixedDepositStatusChipComponent
  ],
  providers: [{ provide: MatPaginatorIntl, useClass: FixedDepositsPaginatorIntl }],
  templateUrl: './fixed-deposit-list.component.html',
  styleUrl: './fixed-deposit-list.component.scss'
})
export class FixedDepositListComponent {
  private readonly fixedDeposits = inject(FixedDepositsService);
  private readonly accountsService = inject(AccountsService);
  private readonly router = inject(Router);

  readonly deposits = signal<FixedDepositResponse[]>([]);
  readonly state = signal<ViewState>('loading');
  /** Translation key of the load error. */
  readonly errorMessage = signal<string | null>(null);
  readonly pageIndex = signal(0);
  readonly pageSize = signal(20);
  readonly totalElements = signal(0);
  /** Account type by number; the deposits API doesn't have it. Stays empty if the accounts can't be loaded. */
  readonly accountTypes = signal<ReadonlyMap<string, AccountType>>(new Map());

  readonly typeKeys = ACCOUNT_TYPE_KEYS;
  readonly pageSizeOptions = FIXED_DEPOSIT_PAGE_SIZES;
  readonly displayedColumns = ['account', 'amount', 'termRate', 'maturesAt', 'payoutAmount', 'status'];

  constructor() {
    this.accountsService.list().subscribe({
      next: (accounts) => this.accountTypes.set(new Map(accounts.map((a) => [a.accountNumber, a.type]))),
      error: () => this.accountTypes.set(new Map())
    });
    this.load();
  }

  load(): void {
    this.state.set('loading');
    this.fixedDeposits.list(this.pageIndex(), this.pageSize()).subscribe({
      next: (page) => {
        this.deposits.set(page.content);
        this.totalElements.set(page.totalElements);
        this.state.set(page.content.length === 0 && this.pageIndex() === 0 ? 'empty' : 'loaded');
      },
      error: (error: HttpErrorResponse) => {
        this.errorMessage.set(keyForProblemDetail(error.error as ProblemDetail | undefined));
        this.state.set('error');
      }
    });
  }

  onPageChange(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.load();
  }

  view(id: string): void {
    this.router.navigate(['/fixed-deposits', id]);
  }
}
