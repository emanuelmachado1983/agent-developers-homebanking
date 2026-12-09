import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { AccountResponse, ProblemDetail } from '../../../../core/api/models';
import { messageForProblemDetail } from '../../../../core/errors/error-messages';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../../shared/components/error-state/error-state.component';
import { AccountNumberDisplayComponent } from '../../../../shared/components/account-number-display/account-number-display.component';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { ACCOUNT_TYPE_LABELS } from '../../account-labels';
import { AccountsService } from '../../services/accounts.service';
import { OpenAccountDialogComponent } from '../../dialogs/open-account/open-account-dialog.component';

type ViewState = 'loading' | 'loaded' | 'empty' | 'error';

@Component({
  selector: 'app-account-list',
  standalone: true,
  imports: [
    MatButtonModule,
    MatCardModule,
    MatIconModule,
    MatProgressBarModule,
    EmptyStateComponent,
    ErrorStateComponent,
    AccountNumberDisplayComponent,
    MoneyPipe
  ],
  templateUrl: './account-list.component.html',
  styleUrl: './account-list.component.scss'
})
export class AccountListComponent {
  private readonly accountsService = inject(AccountsService);
  private readonly dialog = inject(MatDialog);
  private readonly snackBar = inject(MatSnackBar);
  private readonly router = inject(Router);

  readonly accounts = signal<AccountResponse[]>([]);
  readonly state = signal<ViewState>('loading');
  readonly errorMessage = signal<string | null>(null);

  readonly typeLabels = ACCOUNT_TYPE_LABELS;

  constructor() {
    this.load();
  }

  load(): void {
    this.state.set('loading');
    this.accountsService.list().subscribe({
      next: (accounts) => {
        this.accounts.set(accounts);
        this.state.set(accounts.length === 0 ? 'empty' : 'loaded');
      },
      error: (error: HttpErrorResponse) => {
        const problem = error.error as ProblemDetail | undefined;
        this.errorMessage.set(messageForProblemDetail(problem));
        this.state.set('error');
      }
    });
  }

  openAccount(): void {
    const dialogRef = this.dialog.open(OpenAccountDialogComponent, { width: '360px' });
    dialogRef.afterClosed().subscribe((account) => {
      if (account) {
        this.accounts.update((current) => [...current, account]);
        this.state.set('loaded');
        this.snackBar.open('Cuenta abierta', 'Cerrar');
      }
    });
  }

  viewAccount(accountNumber: string): void {
    this.router.navigate(['/accounts', accountNumber]);
  }
}
