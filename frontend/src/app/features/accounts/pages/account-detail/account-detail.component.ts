import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';
import { MatTableModule } from '@angular/material/table';
import { AccountResponse, LedgerEntryResponse, Page, ProblemDetail } from '../../../../core/api/models';
import { keyForProblemDetail } from '../../../../core/errors/error-messages';
import { AccountNumberDisplayComponent } from '../../../../shared/components/account-number-display/account-number-display.component';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../../shared/components/error-state/error-state.component';
import { DateTimePipe } from '../../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { ACCOUNT_TYPE_KEYS, entryTypeKey } from '../../account-labels';
import { MoneyMovementDialogComponent } from '../../dialogs/money-movement/money-movement-dialog.component';
import { AccountsService } from '../../services/accounts.service';

type ViewState = 'loading' | 'loaded' | 'error';
type EntriesState = 'loading' | 'loaded' | 'empty' | 'error';

const CREDIT_ENTRY_TYPES = new Set(['DEPOSIT', 'TRANSFER_IN', 'TRANSFER_REVERSAL', 'FIXED_DEPOSIT_PAYOUT', 'LOAN_DISBURSEMENT']);

@Component({
  selector: 'app-account-detail',
  standalone: true,
  imports: [
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatIconModule,
    MatPaginatorModule,
    MatProgressBarModule,
    MatTableModule,
    AccountNumberDisplayComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    MoneyPipe,
    DateTimePipe,
    TranslocoPipe
  ],
  templateUrl: './account-detail.component.html',
  styleUrl: './account-detail.component.scss'
})
export class AccountDetailComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly accountsService = inject(AccountsService);
  private readonly dialog = inject(MatDialog);
  private readonly snackBar = inject(MatSnackBar);
  private readonly transloco = inject(TranslocoService);

  readonly accountNumber = this.route.snapshot.paramMap.get('number') ?? '';

  readonly account = signal<AccountResponse | null>(null);
  readonly state = signal<ViewState>('loading');
  /** Translation key of the load error. */
  readonly errorMessage = signal<string | null>(null);

  readonly entries = signal<LedgerEntryResponse[]>([]);
  readonly entriesState = signal<EntriesState>('loading');
  readonly entriesError = signal<string | null>(null);
  readonly pageIndex = signal(0);
  readonly pageSize = signal(20);
  readonly totalElements = signal(0);

  readonly typeKeys = ACCOUNT_TYPE_KEYS;
  readonly displayedColumns = ['recordedAt', 'entryType', 'description', 'amount', 'balanceAfter'];

  constructor() {
    this.loadAccount();
    this.loadEntries();
  }

  loadAccount(): void {
    this.state.set('loading');
    this.accountsService.get(this.accountNumber).subscribe({
      next: (account) => {
        this.account.set(account);
        this.state.set('loaded');
      },
      error: (error: HttpErrorResponse) => {
        const problem = error.error as ProblemDetail | undefined;
        this.errorMessage.set(keyForProblemDetail(problem));
        this.state.set('error');
      }
    });
  }

  loadEntries(): void {
    this.entriesState.set('loading');
    this.accountsService.entries(this.accountNumber, this.pageIndex(), this.pageSize()).subscribe({
      next: (page: Page<LedgerEntryResponse>) => {
        this.entries.set(page.content);
        this.totalElements.set(page.totalElements);
        this.entriesState.set(page.content.length === 0 ? 'empty' : 'loaded');
      },
      error: (error: HttpErrorResponse) => {
        const problem = error.error as ProblemDetail | undefined;
        this.entriesError.set(keyForProblemDetail(problem));
        this.entriesState.set('error');
      }
    });
  }

  onPageChange(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.loadEntries();
  }

  entryLabelKey(entryType: string): string {
    return entryTypeKey(entryType);
  }

  isCredit(entryType: string): boolean {
    return CREDIT_ENTRY_TYPES.has(entryType);
  }

  openDeposit(): void {
    this.openMovementDialog('deposit');
  }

  openWithdrawal(): void {
    this.openMovementDialog('withdrawal');
  }

  private openMovementDialog(kind: 'deposit' | 'withdrawal'): void {
    const account = this.account();
    if (!account) {
      return;
    }
    const dialogRef = this.dialog.open(MoneyMovementDialogComponent, {
      width: '360px',
      data: { account, kind }
    });
    dialogRef.afterClosed().subscribe((entry) => {
      if (entry) {
        this.account.update((current) => (current ? { ...current, balance: entry.balanceAfter } : current));
        this.pageIndex.set(0);
        this.loadEntries();
        const message = kind === 'deposit' ? 'accounts.detail.depositDone' : 'accounts.detail.withdrawalDone';
        this.snackBar.open(this.transloco.translate(message), this.transloco.translate('common.actions.close'));
      }
    });
  }
}
