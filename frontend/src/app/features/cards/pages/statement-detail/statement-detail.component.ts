import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { TranslocoPipe } from '@jsverse/transloco';
import { CardResponse, ProblemDetail, StatementLine, StatementResponse } from '../../../../core/api/models';
import { keyForProblemDetail } from '../../../../core/errors/error-messages';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../../shared/components/error-state/error-state.component';
import { DateTimePipe } from '../../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { categoryIcon, categoryKey, hasOutstanding, statementState } from '../../card-helpers';
import { isZero } from '../../card-money';
import { StatementStateChipComponent } from '../../components/statement-state-chip.component';
import { CardsService } from '../../services/cards.service';

type ViewState = 'loading' | 'loaded' | 'notFound' | 'error';

@Component({
  selector: 'app-statement-detail',
  standalone: true,
  imports: [
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatIconModule,
    MatProgressBarModule,
    DateTimePipe,
    MoneyPipe,
    TranslocoPipe,
    EmptyStateComponent,
    ErrorStateComponent,
    StatementStateChipComponent
  ],
  templateUrl: './statement-detail.component.html',
  styleUrl: './statement-detail.component.scss'
})
export class StatementDetailComponent {
  private readonly cards = inject(CardsService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  readonly number = this.route.snapshot.paramMap.get('number') ?? '';

  readonly statement = signal<StatementResponse | null>(null);
  readonly card = signal<CardResponse | null>(null);
  readonly state = signal<ViewState>('loading');
  readonly errorMessage = signal<string | null>(null);

  readonly categoryKey = categoryKey;
  readonly categoryIcon = categoryIcon;

  /** The last statement of the card, when this is it (chip, outstanding and "Pay"). */
  readonly last = computed(() => {
    const statement = this.statement();
    const last = this.card()?.lastStatement;
    return statement && last && last.number === statement.number ? last : null;
  });
  readonly lastState = computed(() => {
    const last = this.last();
    return last ? statementState(last) : null;
  });
  readonly canPay = computed(() => {
    const card = this.card();
    return !!this.last() && !!card && hasOutstanding(card);
  });

  constructor() {
    this.load();
  }

  load(): void {
    this.state.set('loading');
    this.cards.loadCard().subscribe({
      next: (card) => {
        if (!card) {
          this.router.navigate(['/cards']);
          return;
        }
        this.card.set(card);
        this.cards.statement(this.number).subscribe({
          next: (statement) => {
            this.statement.set(statement);
            this.state.set('loaded');
          },
          error: (error: HttpErrorResponse) => this.onError(error)
        });
      },
      error: (error: HttpErrorResponse) => this.onError(error)
    });
  }

  private onError(error: HttpErrorResponse): void {
    const problem = error.error as ProblemDetail | undefined;
    if (problem?.errorCode === 'STATEMENT_NOT_FOUND') {
      this.state.set('notFound');
      return;
    }
    this.errorMessage.set(keyForProblemDetail(problem));
    this.state.set('error');
  }

  /** Amounts that are subtracted (payments) are shown with a minus sign; zero has none. */
  isZero(amount: string): boolean {
    return isZero(amount);
  }

  trackLine(index: number, line: StatementLine): string {
    return `${index}-${line.type}-${line.date}`;
  }
}
