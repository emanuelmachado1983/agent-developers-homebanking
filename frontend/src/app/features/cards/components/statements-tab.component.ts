import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, input, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatPaginatorIntl, MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { TranslocoPipe } from '@jsverse/transloco';
import { ProblemDetail, StatementResponse } from '../../../core/api/models';
import { keyForProblemDetail } from '../../../core/errors/error-messages';
import { EmptyStateComponent } from '../../../shared/components/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../shared/components/error-state/error-state.component';
import { DateTimePipe } from '../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../shared/pipes/money.pipe';
import { CardsPaginatorIntl } from '../cards-paginator-intl';
import { CardsService } from '../services/cards.service';
import { CARD_PAGE_SIZES } from './purchases-tab.component';

type ViewState = 'loading' | 'loaded' | 'empty' | 'error';

/** Statements tab of the card home: newest first, paginated; every row links to the detail. */
@Component({
  selector: 'app-card-statements-tab',
  standalone: true,
  imports: [
    RouterLink,
    MatCardModule,
    MatPaginatorModule,
    MatProgressBarModule,
    MatTableModule,
    MoneyPipe,
    DateTimePipe,
    TranslocoPipe,
    EmptyStateComponent,
    ErrorStateComponent
  ],
  providers: [{ provide: MatPaginatorIntl, useClass: CardsPaginatorIntl }],
  template: `
    @switch (state()) {
      @case ('loading') {
        <mat-progress-bar mode="indeterminate" [attr.aria-label]="'cards.statements.loading' | transloco" />
        <div class="hb-skeleton-list" aria-hidden="true">
          @for (row of [1, 2, 3]; track row) {
            <div class="hb-skeleton hb-skeleton--row"></div>
          }
        </div>
      }
      @case ('error') {
        <app-error-state [messageKey]="errorMessage() ?? 'errors.default'" (retry)="load()" />
      }
      @case ('empty') {
        <app-empty-state messageKey="cards.statements.empty" icon="description">
          @if (nextClosingAt(); as closing) {
            <p>{{ 'cards.statements.nextClosing' | transloco: { date: (closing | dateTime: 'date') } }}</p>
          }
        </app-empty-state>
      }
      @case ('loaded') {
        <div class="hb-purchases-wrapper">
          <table mat-table [dataSource]="items()" class="hb-purchases-table">
            <ng-container matColumnDef="number">
              <th mat-header-cell *matHeaderCellDef>{{ 'cards.statements.columns.number' | transloco }}</th>
              <td mat-cell *matCellDef="let s">
                <a [routerLink]="['/cards/statements', s.number]">
                  {{ 'cards.statements.numberLabel' | transloco: { number: s.number } }}
                </a>
              </td>
            </ng-container>
            <ng-container matColumnDef="closing">
              <th mat-header-cell *matHeaderCellDef>{{ 'cards.statements.columns.closing' | transloco }}</th>
              <td mat-cell *matCellDef="let s">{{ s.closingAt | dateTime: 'date' }}</td>
            </ng-container>
            <ng-container matColumnDef="due">
              <th mat-header-cell *matHeaderCellDef>{{ 'cards.statements.columns.due' | transloco }}</th>
              <td mat-cell *matCellDef="let s">{{ s.dueAt | dateTime: 'date' }}</td>
            </ng-container>
            <ng-container matColumnDef="total">
              <th mat-header-cell *matHeaderCellDef class="hb-amount-col">{{ 'cards.statements.columns.total' | transloco }}</th>
              <td mat-cell *matCellDef="let s" class="hb-amount-col hb-amount">{{ s.totalBalance | money: 'ARS' }}</td>
            </ng-container>
            <ng-container matColumnDef="minimum">
              <th mat-header-cell *matHeaderCellDef class="hb-amount-col">{{ 'cards.statements.columns.minimum' | transloco }}</th>
              <td mat-cell *matCellDef="let s" class="hb-amount-col hb-amount">{{ s.minimumPayment | money: 'ARS' }}</td>
            </ng-container>
            <tr mat-header-row *matHeaderRowDef="columns"></tr>
            <tr mat-row *matRowDef="let row; columns: columns" class="hb-row-link" tabindex="-1" (click)="open(row.number)"></tr>
          </table>

          <ul class="hb-purchase-cards">
            @for (s of items(); track s.number) {
              <li>
                <mat-card class="hb-purchase-card">
                  <mat-card-content>
                    <div class="hb-purchase-card__row">
                      <a class="hb-purchase-card__merchant" [routerLink]="['/cards/statements', s.number]">
                        {{ 'cards.statements.numberLabel' | transloco: { number: s.number } }}
                      </a>
                      <span class="hb-purchase-card__amount hb-amount">{{ s.totalBalance | money: 'ARS' }}</span>
                    </div>
                    <dl class="hb-purchase-card__details">
                      <dt>{{ 'cards.statements.columns.closing' | transloco }}</dt>
                      <dd>{{ s.closingAt | dateTime: 'date' }}</dd>
                      <dt>{{ 'cards.statements.columns.due' | transloco }}</dt>
                      <dd>{{ s.dueAt | dateTime: 'date' }}</dd>
                      <dt>{{ 'cards.statements.columns.minimum' | transloco }}</dt>
                      <dd class="hb-amount">{{ s.minimumPayment | money: 'ARS' }}</dd>
                    </dl>
                  </mat-card-content>
                </mat-card>
              </li>
            }
          </ul>
        </div>

        <mat-paginator
          [length]="totalElements()"
          [pageSize]="pageSize()"
          [pageIndex]="pageIndex()"
          [pageSizeOptions]="pageSizeOptions"
          (page)="onPageChange($event)"
          [attr.aria-label]="'cards.statements.pagination' | transloco"
        />
      }
    }
  `,
  styleUrl: './card-lists.scss'
})
export class CardStatementsTabComponent {
  private readonly cards = inject(CardsService);
  private readonly router = inject(Router);

  /** Next closing date, shown in the empty state. */
  readonly nextClosingAt = input<string | null>(null);

  readonly items = signal<StatementResponse[]>([]);
  readonly state = signal<ViewState>('loading');
  readonly errorMessage = signal<string | null>(null);
  readonly pageIndex = signal(0);
  readonly pageSize = signal(20);
  readonly totalElements = signal(0);

  readonly pageSizeOptions = CARD_PAGE_SIZES;
  readonly columns = ['number', 'closing', 'due', 'total', 'minimum'];

  constructor() {
    this.load();
  }

  load(): void {
    this.state.set('loading');
    this.cards.statements(this.pageIndex(), this.pageSize()).subscribe({
      next: (page) => {
        this.items.set(page.content);
        this.totalElements.set(page.totalElements);
        this.state.set(page.content.length === 0 && this.pageIndex() === 0 ? 'empty' : 'loaded');
      },
      error: (error: HttpErrorResponse) => {
        this.errorMessage.set(keyForProblemDetail(error.error as ProblemDetail | undefined));
        this.state.set('error');
      }
    });
  }

  onPageChange(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.load();
  }

  open(number: number): void {
    this.router.navigate(['/cards/statements', number]);
  }
}
