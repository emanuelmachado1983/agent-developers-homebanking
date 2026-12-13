import { Component, computed, input } from '@angular/core';
import { MatChipsModule } from '@angular/material/chips';
import { MatIconModule } from '@angular/material/icon';
import { MovementTransferStatus, TransferStatus } from '../../../core/api/models';

interface StatusPresentation {
  label: string;
  cssClass: string;
  icon: string;
}

/** Transfer statuses plus the `IN_PROGRESS` value of the movements read model. */
export type ChipStatus = TransferStatus | MovementTransferStatus;

const PRESENTATIONS: Record<ChipStatus, StatusPresentation> = {
  IN_PROGRESS: { label: 'Procesando…', cssClass: 'status-chip--pending', icon: 'hourglass_top' },
  PENDING: { label: 'Procesando…', cssClass: 'status-chip--pending', icon: 'hourglass_top' },
  DEBITED: { label: 'Procesando…', cssClass: 'status-chip--pending', icon: 'hourglass_top' },
  COMPENSATING: { label: 'Procesando…', cssClass: 'status-chip--pending', icon: 'hourglass_top' },
  COMPLETED: { label: 'Completada', cssClass: 'status-chip--success', icon: 'check_circle' },
  FAILED: { label: 'Fallida', cssClass: 'status-chip--error', icon: 'error' },
  REQUIRES_ATTENTION: { label: 'En revisión', cssClass: 'status-chip--error', icon: 'error' }
};

/** Visual status indicator for a transfer. Color is never the only signal: icon + text too. */
@Component({
  selector: 'app-transfer-status-chip',
  standalone: true,
  imports: [MatChipsModule, MatIconModule],
  template: `
    <span class="status-chip" [class]="presentation().cssClass" role="status">
      <mat-icon fontSet="material-symbols-outlined" aria-hidden="true">{{ presentation().icon }}</mat-icon>
      {{ presentation().label }}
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
