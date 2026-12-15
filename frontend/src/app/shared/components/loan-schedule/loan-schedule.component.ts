import { Component, computed, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { TranslocoPipe } from '@jsverse/transloco';
import { Currency, InstallmentStatus, LoanQuoteInstallment } from '../../../core/api/models';
import { DateTimePipe } from '../../pipes/date-time.pipe';
import { MoneyPipe } from '../../pipes/money.pipe';

/** A row of a schedule: the simulated ones have only the figures; the ones of a loan also have dates and status. */
export interface ScheduleRow extends LoanQuoteInstallment {
  dueAt?: string | null;
  status?: InstallmentStatus;
  overdue?: boolean;
  paidAt?: string | null;
}

export type InstallmentView = 'PAID' | 'SCHEDULED' | 'COLLECTING' | 'OVERDUE';

/** What an installment chip shows: `overdue: true` wins over a SCHEDULED/COLLECTING domain status. */
export function installmentView(row: Pick<ScheduleRow, 'status' | 'overdue'>): InstallmentView {
  if (row.status === 'PAID') {
    return 'PAID';
  }
  if (row.overdue || row.status === 'OVERDUE') {
    return 'OVERDUE';
  }
  return row.status === 'COLLECTING' ? 'COLLECTING' : 'SCHEDULED';
}

const VIEW_ICONS: Record<InstallmentView, string> = {
  PAID: 'check_circle',
  SCHEDULED: 'schedule',
  COLLECTING: 'hourglass_top',
  OVERDUE: 'warning'
};

/**
 * The installments of a loan: a table on desktop, compact cards on mobile (no horizontal scroll). With `withStatus`
 * it adds due dates and one status chip per installment (loans already disbursed); without it, it is a plain plan.
 */
@Component({
  selector: 'app-loan-schedule',
  standalone: true,
  imports: [MatIconModule, TranslocoPipe, DateTimePipe, MoneyPipe],
  templateUrl: './loan-schedule.component.html',
  styleUrl: './loan-schedule.component.scss'
})
export class LoanScheduleComponent {
  readonly rows = input.required<readonly ScheduleRow[]>();
  readonly currency = input.required<Currency>();
  readonly withStatus = input(false);

  readonly items = computed(() =>
    this.rows().map((row) => {
      const view = installmentView(row);
      return { row, view, icon: VIEW_ICONS[view], labelKey: `loans.installment.${view}` };
    })
  );
}
