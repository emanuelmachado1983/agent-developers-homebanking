import { Component, computed, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { TranslocoPipe } from '@jsverse/transloco';
import { STATEMENT_STATE_KEYS, StatementState } from '../card-helpers';

const ICONS: Record<StatementState, string> = {
  PAID: 'check_circle',
  MINIMUM_COVERED: 'task_alt',
  OVERDUE: 'error',
  DUE: 'schedule'
};

const CLASSES: Record<StatementState, string> = {
  PAID: 'status-chip--success',
  MINIMUM_COVERED: 'status-chip--pending',
  OVERDUE: 'status-chip--error',
  DUE: 'status-chip--pending'
};

/** State of the last statement (paid / minimum paid / overdue / due). Color is never the only signal. */
@Component({
  selector: 'app-statement-state-chip',
  standalone: true,
  imports: [MatIconModule, TranslocoPipe],
  template: `
    <span class="status-chip" [class]="cssClass()">
      <mat-icon aria-hidden="true">{{ icon() }}</mat-icon>
      {{ labelKey() | transloco }}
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
export class StatementStateChipComponent {
  readonly state = input.required<StatementState>();

  readonly labelKey = computed(() => STATEMENT_STATE_KEYS[this.state()]);
  readonly icon = computed(() => ICONS[this.state()]);
  readonly cssClass = computed(() => CLASSES[this.state()]);
}
