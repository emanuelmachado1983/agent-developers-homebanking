import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatTabsModule } from '@angular/material/tabs';
import { TranslocoPipe } from '@jsverse/transloco';
import { map } from 'rxjs';
import { CardResponse, ProblemDetail } from '../../../../core/api/models';
import { keyForProblemDetail } from '../../../../core/errors/error-messages';
import { ErrorStateComponent } from '../../../../shared/components/error-state/error-state.component';
import { DateTimePipe } from '../../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { hasOutstanding, statementState } from '../../card-helpers';
import { CardBlockedBannerComponent } from '../../components/blocked-banner.component';
import { CardVisualComponent } from '../../components/card-visual.component';
import { CardPurchasesTabComponent } from '../../components/purchases-tab.component';
import { CardStatementsTabComponent } from '../../components/statements-tab.component';
import { StatementStateChipComponent } from '../../components/statement-state-chip.component';
import { CardsService } from '../../services/cards.service';

type ViewState = 'loading' | 'error' | 'noCard' | 'ready';

export const CARD_TABS = ['purchases', 'statements'] as const;
export type CardTab = (typeof CARD_TABS)[number];

/** `/cards`: the request page without a card, the card home with one (SPEC-017). */
@Component({
  selector: 'app-card-home',
  standalone: true,
  imports: [
    RouterLink,
    MatButtonModule,
    MatIconModule,
    MatProgressBarModule,
    MatProgressSpinnerModule,
    MatTabsModule,
    DateTimePipe,
    MoneyPipe,
    TranslocoPipe,
    ErrorStateComponent,
    CardBlockedBannerComponent,
    CardVisualComponent,
    CardPurchasesTabComponent,
    CardStatementsTabComponent,
    StatementStateChipComponent
  ],
  templateUrl: './card-home.component.html',
  styleUrl: './card-home.component.scss'
})
export class CardHomeComponent {
  private readonly cards = inject(CardsService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  readonly state = signal<ViewState>('loading');
  readonly errorMessage = signal<string | null>(null);
  readonly card = signal<CardResponse | null>(null);

  /** The status changed to BLOCKED while the user was on the page: the banner announces itself. */
  readonly announceBlocked = signal(false);

  readonly requesting = signal(false);
  /** Translation key of the error of the request (shown inline). */
  readonly requestError = signal<string | null>(null);
  readonly needsArsAccount = signal(false);

  readonly blocked = computed(() => this.card()?.status === 'BLOCKED');
  readonly canPay = computed(() => {
    const card = this.card();
    return !!card && hasOutstanding(card);
  });
  readonly stateOfLast = computed(() => {
    const last = this.card()?.lastStatement;
    return last ? statementState(last) : null;
  });

  private readonly tabParam = toSignal(this.route.queryParamMap.pipe(map((params) => params.get('tab'))), {
    initialValue: this.route.snapshot?.queryParamMap?.get('tab') ?? null
  });
  readonly selectedIndex = computed(() => {
    const index = CARD_TABS.findIndex((tab) => tab === this.tabParam());
    return index < 0 ? 0 : index;
  });

  constructor() {
    this.load();
  }

  load(): void {
    const previous = this.card();
    this.state.set('loading');
    this.cards.loadCard().subscribe({
      next: (card) => {
        this.card.set(card);
        this.announceBlocked.set(!!previous && previous.status !== 'BLOCKED' && card?.status === 'BLOCKED');
        this.state.set(card ? 'ready' : 'noCard');
      },
      error: (error: HttpErrorResponse) => {
        this.errorMessage.set(keyForProblemDetail(error.error as ProblemDetail | undefined));
        this.state.set('error');
      }
    });
  }

  requestCard(): void {
    if (this.requesting()) {
      return;
    }
    this.requesting.set(true);
    this.requestError.set(null);
    this.needsArsAccount.set(false);
    this.cards.requestCard().subscribe({
      next: (card) => {
        this.requesting.set(false);
        this.card.set(card);
        this.state.set('ready');
      },
      error: (error: HttpErrorResponse) => {
        this.requesting.set(false);
        const problem = error.error as ProblemDetail | undefined;
        if (problem?.errorCode === 'CARD_ALREADY_EXISTS') {
          this.load();
          return;
        }
        this.needsArsAccount.set(problem?.errorCode === 'ARS_ACCOUNT_REQUIRED');
        this.requestError.set(keyForProblemDetail(problem));
      }
    });
  }

  onTabChange(index: number): void {
    if (index === this.selectedIndex()) {
      return;
    }
    this.router.navigate([], { relativeTo: this.route, queryParams: { tab: CARD_TABS[index] }, replaceUrl: true });
  }
}
