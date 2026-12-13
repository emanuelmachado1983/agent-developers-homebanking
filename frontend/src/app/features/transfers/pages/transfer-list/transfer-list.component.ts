import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorIntl, MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { TranslocoPipe } from '@jsverse/transloco';
import { TransfersPaginatorIntl } from '../../../../core/i18n/material-intl';
import { ProblemDetail, TransferResponse } from '../../../../core/api/models';
import { keyForProblemDetail } from '../../../../core/errors/error-messages';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { DateTimePipe } from '../../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../../shared/components/error-state/error-state.component';
import { TransferStatusChipComponent } from '../../../../shared/components/transfer-status-chip/transfer-status-chip.component';
import { TransfersService } from '../../services/transfers.service';

type ViewState = 'loading' | 'loaded' | 'empty' | 'error';

@Component({
  selector: 'app-transfer-list',
  standalone: true,
  imports: [
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatIconModule,
    MatPaginatorModule,
    MatProgressBarModule,
    MatTableModule,
    AccountNumberPipe,
    MoneyPipe,
    DateTimePipe,
    TranslocoPipe,
    EmptyStateComponent,
    ErrorStateComponent,
    TransferStatusChipComponent
  ],
  providers: [{ provide: MatPaginatorIntl, useClass: TransfersPaginatorIntl }],
  templateUrl: './transfer-list.component.html',
  styleUrl: './transfer-list.component.scss'
})
export class TransferListComponent {
  private readonly transfersService = inject(TransfersService);
  private readonly router = inject(Router);

  readonly transfers = signal<TransferResponse[]>([]);
  readonly state = signal<ViewState>('loading');
  /** Translation key of the load error. */
  readonly errorMessage = signal<string | null>(null);
  readonly pageIndex = signal(0);
  readonly pageSize = signal(20);
  readonly totalElements = signal(0);

  readonly displayedColumns = ['createdAt', 'sourceAccountNumber', 'destinationAccountNumber', 'amount', 'status'];

  constructor() {
    this.load();
  }

  load(): void {
    this.state.set('loading');
    this.transfersService.list(this.pageIndex(), this.pageSize()).subscribe({
      next: (page) => {
        this.transfers.set(page.content);
        this.totalElements.set(page.totalElements);
        this.state.set(page.content.length === 0 ? 'empty' : 'loaded');
      },
      error: (error: HttpErrorResponse) => {
        const problem = error.error as ProblemDetail | undefined;
        this.errorMessage.set(keyForProblemDetail(problem));
        this.state.set('error');
      }
    });
  }

  onPageChange(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.load();
  }

  viewTransfer(id: string): void {
    this.router.navigate(['/transfers', id]);
  }
}
