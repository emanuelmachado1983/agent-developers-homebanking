import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';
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
  /** True while the status is being polled (drives the spinner). */
  readonly polling = signal(false);
  /** Non-blocking error shown when polling fails after a transfer was already loaded. */
  readonly pollError = signal<string | null>(null);

  readonly isFinal = computed(() => {
    const transfer = this.transfer();
    return !!transfer && (TRANSFER_FINAL_STATES as readonly string[]).includes(transfer.status);
  });

  /** Polling ended (30 s) and the transfer is still PENDING / DEBITED / COMPENSATING. */
  readonly timedOut = computed(
    () => this.state() === 'loaded' && !this.polling() && !this.isFinal() && !this.pollError()
  );

  private subscription: Subscription | null = null;

  get failureMessage(): string {
    return messageForTransferFailureReason(this.transfer()?.failureReason);
  }

  ngOnInit(): void {
    this.destroyRef.onDestroy(() => this.stopPolling());
    this.startPolling();
  }

  /** (Re)starts the polling; keeps an already loaded transfer on screen while it runs. */
  startPolling(): void {
    this.stopPolling();
    if (!this.transfer()) {
      this.state.set('loading');
    }
    this.pollError.set(null);
    this.polling.set(true);

    this.subscription = this.transfersService.pollUntilFinal(this.transferId).subscribe({
      next: (transfer) => {
        this.transfer.set(transfer);
        this.state.set('loaded');
      },
      error: (error: HttpErrorResponse) => {
        this.polling.set(false);
        const problem = error.error as ProblemDetail | undefined;
        const message = messageForProblemDetail(problem);
        if (this.transfer()) {
          this.pollError.set(message);
        } else {
          this.errorMessage.set(message);
          this.state.set('error');
        }
      },
      complete: () => this.polling.set(false)
    });
  }

  private stopPolling(): void {
    this.subscription?.unsubscribe();
    this.subscription = null;
  }
}
