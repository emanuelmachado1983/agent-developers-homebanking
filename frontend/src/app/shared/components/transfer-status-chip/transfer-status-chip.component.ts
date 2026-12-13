import { Component, computed, input } from '@angular/core';
import { MatChipsModule } from '@angular/material/chips';
import { MatIconModule } from '@angular/material/icon';
import { TranslocoPipe } from '@jsverse/transloco';
import { MovementTransferStatus, TransferStatus } from '../../../core/api/models';

interface StatusPresentation {
  labelKey: string;
  cssClass: string;
  icon: string;
}

/** Transfer statuses plus the `IN_PROGRESS` value of the movements read model. */
export type ChipStatus = TransferStatus | MovementTransferStatus;

const PRESENTATIONS: Record<ChipStatus, StatusPresentation> = {
  IN_PROGRESS: { labelKey: 'shared.statusChip.IN_PROGRESS', cssClass: 'status-chip--pending', icon: 'hourglass_top' },
  PENDING: { labelKey: 'shared.statusChip.PENDING', cssClass: 'status-chip--pending', icon: 'hourglass_top' },
  DEBITED: { labelKey: 'shared.statusChip.DEBITED', cssClass: 'status-chip--pending', icon: 'hourglass_top' },
  COMPENSATING: { labelKey: 'shared.statusChip.COMPENSATING', cssClass: 'status-chip--pending', icon: 'hourglass_top' },
  COMPLETED: { labelKey: 'shared.statusChip.COMPLETED', cssClass: 'status-chip--success', icon: 'check_circle' },
  FAILED: { labelKey: 'shared.statusChip.FAILED', cssClass: 'status-chip--error', icon: 'error' },
  REQUIRES_ATTENTION: { labelKey: 'shared.statusChip.REQUIRES_ATTENTION', cssClass: 'status-chip--error', icon: 'error' }
};

/** Visual status indicator for a transfer. Color is never the only signal: icon + text too. */
@Component({
  selector: 'app-transfer-status-chip',
  standalone: true,
  imports: [MatChipsModule, MatIconModule, TranslocoPipe],
  template: `
    <span class="status-chip" [class]="presentation().cssClass" role="status">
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
export class TransferStatusChipComponent {
  readonly status = input.required<ChipStatus>();

  readonly presentation = computed(() => PRESENTATIONS[this.status()]);
}
