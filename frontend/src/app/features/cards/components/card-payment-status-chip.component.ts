import { Component, computed, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { TranslocoPipe } from '@jsverse/transloco';
import { CardPaymentStatus } from '../../../core/api/models';

const PRESENTATIONS: Record<CardPaymentStatus, { icon: string; cssClass: string }> = {
  PENDING: { icon: 'hourglass_top', cssClass: 'status-chip--pending' },
  COMPLETED: { icon: 'check_circle', cssClass: 'status-chip--success' },
  FAILED: { icon: 'error', cssClass: 'status-chip--error' },
  REQUIRES_ATTENTION: { icon: 'policy', cssClass: 'status-chip--pending' }
};

/** Status of a card payment. Color is never the only signal: icon + text too. */
@Component({
  selector: 'app-card-payment-status-chip',
  standalone: true,
  imports: [MatIconModule, TranslocoPipe],
  template: `
    <span class="status-chip" [class]="presentation().cssClass">
      <mat-icon aria-hidden="true">{{ presentation().icon }}</mat-icon>
      {{ 'cards.paymentStatus.' + status() | transloco }}
    </span>
  `,
  styles: `
    .status-chip {
      display: inline-flex;
      align-items: center;
      gap: 4px;
      padding: 4px 12px;
      border-radius: 16px;
      font-size: 0.875rem;
      font-weight: 500;
    }

    .status-chip mat-icon {
      font-size: 18px;
      width: 18px;
      height: 18px;
    }

    .status-chip--pending {
      background: var(--mat-sys-secondary-container, #e0e0e0);
      color: var(--mat-sys-on-secondary-container, #333);
    }

    .status-chip--success {
      background: #e6f4ea;
      color: #1e7e34;
    }

    .status-chip--error {
      background: #fdecea;
      color: #b3261e;
    }
  `
})
export class CardPaymentStatusChipComponent {
  readonly status = input.required<CardPaymentStatus>();

  readonly presentation = computed(() => PRESENTATIONS[this.status()]);
}
