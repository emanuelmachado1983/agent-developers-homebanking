import { Component, computed, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { TranslocoPipe } from '@jsverse/transloco';
import { PaymentStatus } from '../../../core/api/models';

interface StatusPresentation {
  labelKey: string;
  cssClass: string;
  icon: string;
}

const PRESENTATIONS: Record<PaymentStatus, StatusPresentation> = {
  PENDING: { labelKey: 'payments.status.PENDING', cssClass: 'status-chip--pending', icon: 'hourglass_top' },
  COMPLETED: { labelKey: 'payments.status.COMPLETED', cssClass: 'status-chip--success', icon: 'check_circle' },
  FAILED: { labelKey: 'payments.status.FAILED', cssClass: 'status-chip--error', icon: 'error' },
  REQUIRES_ATTENTION: { labelKey: 'payments.status.REQUIRES_ATTENTION', cssClass: 'status-chip--review', icon: 'policy' }
};

/** Visual status indicator for a payment. Color is never the only signal: icon + text too. */
@Component({
  selector: 'app-payment-status-chip',
  standalone: true,
  imports: [MatIconModule, TranslocoPipe],
  template: `
    <span class="status-chip" [class]="presentation().cssClass">
      <mat-icon fontSet="material-symbols-outlined" aria-hidden="true">{{ presentation().icon }}</mat-icon>
      {{ presentation().labelKey | transloco }}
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

    .status-chip--pending,
    .status-chip--review {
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
export class PaymentStatusChipComponent {
  readonly status = input.required<PaymentStatus>();

  readonly presentation = computed(() => PRESENTATIONS[this.status()]);
}
