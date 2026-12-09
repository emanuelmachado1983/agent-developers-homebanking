import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { ProblemDetail, TRANSFER_FINAL_STATES, TransferResponse } from '../../../../core/api/models';
import { messageForProblemDetail, messageForTransferFailureReason } from '../../../../core/errors/error-messages';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { TransferStatusChipComponent } from '../../../../shared/components/transfer-status-chip/transfer-status-chip.component';
import { TransfersService } from '../../services/transfers.service';

type ViewState = 'loading' | 'loaded' | 'error';

@Component({
  selector: 'app-transfer-status',
  standalone: true,
  imports: [
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatIconModule,
    MatProgressSpinnerModule,
    AccountNumberPipe,
    MoneyPipe,
    TransferStatusChipComponent
  ],
  templateUrl: './transfer-status.component.html',
  styleUrl: './transfer-status.component.scss'
})
export class TransferStatusComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly transfersService = inject(TransfersService);
  private readonly destroyRef = inject(DestroyRef);

  readonly transferId = this.route.snapshot.paramMap.get('id') ?? '';

  readonly transfer = signal<TransferResponse | null>(null);
  readonly state = signal<ViewState>('loading');
  readonly errorMessage = signal<string | null>(null);

  get isFinal(): boolean {
    const transfer = this.transfer();
    return !!transfer && (TRANSFER_FINAL_STATES as readonly string[]).includes(transfer.status);
  }

  get failureMessage(): string {
    return messageForTransferFailureReason(this.transfer()?.failureReason);
  }

  ngOnInit(): void {
    const subscription = this.transfersService.pollUntilFinal(this.transferId).subscribe({
      next: (transfer) => {
        this.transfer.set(transfer);
        this.state.set('loaded');
      },
      error: (error: HttpErrorResponse) => {
        const problem = error.error as ProblemDetail | undefined;
        this.errorMessage.set(messageForProblemDetail(problem));
        this.state.set('error');
      }
    });

    this.destroyRef.onDestroy(() => subscription.unsubscribe());
  }
}
