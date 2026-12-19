import { HttpErrorResponse } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { Component, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorIntl, MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { TranslocoPipe } from '@jsverse/transloco';
import { ProblemDetail, PurchaseListItem } from '../../../core/api/models';
import { keyForProblemDetail } from '../../../core/errors/error-messages';
import { EmptyStateComponent } from '../../../shared/components/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../shared/components/error-state/error-state.component';
import { DateTimePipe } from '../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../shared/pipes/money.pipe';
import { categoryIcon, categoryKey } from '../card-helpers';
import { CardsPaginatorIntl } from '../cards-paginator-intl';
import { CardsService } from '../services/cards.service';

type ViewState = 'loading' | 'loaded' | 'empty' | 'error';

/** Page sizes offered (20 / 50 / 100, like the other lists). */
export const CARD_PAGE_SIZES = [20, 50, 100];

/** Purchases tab of the card home: newest first, paginated; a table on desktop, cards on mobile. */
@Component({
  selector: 'app-card-purchases-tab',
  standalone: true,
  imports: [
    NgTemplateOutlet,
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatIconModule,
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
        <mat-progress-bar mode="indeterminate" [attr.aria-label]="'cards.purchases.loading' | transloco" />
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
        <app-empty-state messageKey="cards.purchases.empty" icon="shopping_cart">
          @if (blocked()) {
            <button mat-flat-button color="primary" type="button" disabled aria-describedby="hb-purchases-blocked">
              {{ 'cards.newPurchase' | transloco }}
            </button>
            <span id="hb-purchases-blocked">{{ 'cards.blocked.reason' | transloco }}</span>
          } @else {
            <a routerLink="/cards/purchases/new" mat-flat-button color="primary">{{ 'cards.newPurchase' | transloco }}</a>
          }
        </app-empty-state>
      }
      @case ('loaded') {
        <div class="hb-purchases-wrapper">
          <table mat-table [dataSource]="items()" class="hb-purchases-table">
            <ng-container matColumnDef="date">
              <th mat-header-cell *matHeaderCellDef>{{ 'cards.purchases.columns.date' | transloco }}</th>
              <td mat-cell *matCellDef="let p">{{ p.createdAt | dateTime }}</td>
            </ng-container>
            <ng-container matColumnDef="merchant">
              <th mat-header-cell *matHeaderCellDef>{{ 'cards.purchases.columns.merchant' | transloco }}</th>
              <td mat-cell *matCellDef="let p">{{ p.merchantName }}</td>
            </ng-container>
            <ng-container matColumnDef="category">
              <th mat-header-cell *matHeaderCellDef>{{ 'cards.purchases.columns.category' | transloco }}</th>
              <td mat-cell *matCellDef="let p">
                <span class="hb-category">
                  <mat-icon aria-hidden="true">{{ icon(p.merchantCategory) }}</mat-icon>
                  {{ key(p.merchantCategory) | transloco }}
                </span>
              </td>
            </ng-container>
            <ng-container matColumnDef="amount">
              <th mat-header-cell *matHeaderCellDef class="hb-amount-col">{{ 'cards.purchases.columns.amount' | transloco }}</th>
              <td mat-cell *matCellDef="let p" class="hb-amount-col hb-amount">{{ p.amount | money: 'ARS' }}</td>
            </ng-container>
            <ng-container matColumnDef="installments">
              <th mat-header-cell *matHeaderCellDef>{{ 'cards.purchases.columns.installments' | transloco }}</th>
              <td mat-cell *matCellDef="let p">
                <ng-container *ngTemplateOutlet="installmentsText; context: { $implicit: p }" />
              </td>
            </ng-container>
            <ng-container matColumnDef="billed">
              <th mat-header-cell *matHeaderCellDef>{{ 'cards.purchases.columns.billed' | transloco }}</th>
              <td mat-cell *matCellDef="let p">
                {{ 'cards.purchases.billed' | transloco: { billed: p.billedInstallments, total: p.installments } }}
              </td>
            </ng-container>
            <tr mat-header-row *matHeaderRowDef="columns"></tr>
            <tr mat-row *matRowDef="let row; columns: columns"></tr>
          </table>

          <ul class="hb-purchase-cards">
            @for (p of items(); track p.id) {
              <li>
                <mat-card class="hb-purchase-card">
                  <mat-card-content>
                    <div class="hb-purchase-card__row">
                      <span class="hb-purchase-card__merchant">{{ p.merchantName }}</span>
                      <span class="hb-purchase-card__amount hb-amount">{{ p.amount | money: 'ARS' }}</span>
                    </div>
                    <dl class="hb-purchase-card__details">
                      <dt>{{ 'cards.purchases.columns.date' | transloco }}</dt>
                      <dd>{{ p.createdAt | dateTime }}</dd>
                      <dt>{{ 'cards.purchases.columns.category' | transloco }}</dt>
                      <dd>
                        <span class="hb-category">
                          <mat-icon aria-hidden="true">{{ icon(p.merchantCategory) }}</mat-icon>
                          {{ key(p.merchantCategory) | transloco }}
                        </span>
                      </dd>
                      <dt>{{ 'cards.purchases.columns.installments' | transloco }}</dt>
                      <dd><ng-container *ngTemplateOutlet="installmentsText; context: { $implicit: p }" /></dd>
                      <dt>{{ 'cards.purchases.columns.billed' | transloco }}</dt>
                      <dd>{{ 'cards.purchases.billed' | transloco: { billed: p.billedInstallments, total: p.installments } }}</dd>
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
          [attr.aria-label]="'cards.purchases.pagination' | transloco"
        />
      }
    }

    <ng-template #installmentsText let-p>
      @if (p.installments === 1) {
        {{ 'cards.installments.single' | transloco }}
      } @else {
        {{ 'cards.installments.each' | transloco: { count: p.installments, amount: (p.installmentRows[0]?.amount | money: 'ARS') } }}
      }
    </ng-template>
  `,
  styleUrl: './card-lists.scss'
})
export class CardPurchasesTabComponent {
  private readonly cards = inject(CardsService);

  /** The card is BLOCKED: the empty state's "New purchase" is disabled with its reason. */
  readonly blocked = input(false);

  readonly items = signal<PurchaseListItem[]>([]);
  readonly state = signal<ViewState>('loading');
  readonly errorMessage = signal<string | null>(null);
  readonly pageIndex = signal(0);
  readonly pageSize = signal(20);
  readonly totalElements = signal(0);

  readonly pageSizeOptions = CARD_PAGE_SIZES;
  readonly columns = ['date', 'merchant', 'category', 'amount', 'installments', 'billed'];
  readonly key = categoryKey;
  readonly icon = categoryIcon;

  constructor() {
    this.load();
  }

  load(): void {
    this.state.set('loading');
    this.cards.purchases(this.pageIndex(), this.pageSize()).subscribe({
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
}
