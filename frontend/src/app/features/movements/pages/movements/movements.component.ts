import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NgTemplateOutlet } from '@angular/common';
import { AbstractControl, FormControl, FormGroup, FormGroupDirective, NgForm, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, ParamMap, Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { DateAdapter, ErrorStateMatcher, MatOptionModule, provideNativeDateAdapter } from '@angular/material/core';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { TranslocoPipe, TranslocoService } from '@jsverse/transloco';
import {
  AccountResponse,
  AccountType,
  LedgerEntryType,
  MovementCurrencyTotals,
  MovementResponse,
  ProblemDetail
} from '../../../../core/api/models';
import { TranslationRef, keyForProblemDetail } from '../../../../core/errors/error-messages';
import { LanguageService } from '../../../../core/i18n/language.service';
import { LocalizedDateAdapter } from '../../../../core/i18n/localized-date-adapter';
import { EmptyStateComponent } from '../../../../shared/components/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../../shared/components/error-state/error-state.component';
import { TransferStatusChipComponent } from '../../../../shared/components/transfer-status-chip/transfer-status-chip.component';
import { AccountNumberPipe } from '../../../../shared/pipes/account-number.pipe';
import { DateTimePipe } from '../../../../shared/pipes/date-time.pipe';
import { MoneyPipe } from '../../../../shared/pipes/money.pipe';
import { ACCOUNT_TYPE_KEYS, CURRENCY_KEYS, ENTRY_TYPE_KEYS, entryTypeKey } from '../../../accounts/account-labels';
import { AccountsService } from '../../../accounts/services/accounts.service';
import {
  DayPeriod,
  MOVEMENT_TYPE_ORDER,
  MovementFilters,
  PERIOD_PRESETS,
  PeriodPreset,
  activePreset,
  effectivePeriod,
  hasActiveFilters,
  isCanonicalUrl,
  parseFilters,
  presetPeriod,
  toQueryParams
} from '../../movement-filters';
import { counterpartyText, netSign, withoutSign } from '../../movement-presentation';
import { MovementQuery, MovementsService } from '../../services/movements.service';
import { formatDay, parseDay, toUtcRange } from '../../utc-range';

type ListState = 'loading' | 'loaded' | 'empty' | 'error';
type SummaryState = 'loading' | 'loaded' | 'error';

/** Value of the "All accounts" option (mat-select does not select options whose value is null). */
export const ALL_ACCOUNTS = '';

const ACCOUNT_NOT_FOUND_KEY = 'errors.ACCOUNT_NOT_FOUND';

@Component({
  selector: 'app-movements',
  standalone: true,
  imports: [
    NgTemplateOutlet,
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatDatepickerModule,
    MatFormFieldModule,
    MatIconModule,
    MatOptionModule,
    MatPaginatorModule,
    MatSelectModule,
    MatTableModule,
    AccountNumberPipe,
    MoneyPipe,
    DateTimePipe,
    TranslocoPipe,
    EmptyStateComponent,
    ErrorStateComponent,
    TransferStatusChipComponent
  ],
  providers: [provideNativeDateAdapter(), { provide: DateAdapter, useClass: LocalizedDateAdapter }],
  templateUrl: './movements.component.html',
  styleUrl: './movements.component.scss'
})
export class MovementsComponent {
  private readonly movementsService = inject(MovementsService);
  private readonly accountsService = inject(AccountsService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly language = inject(LanguageService);
  private readonly transloco = inject(TranslocoService);

  readonly typeKeys = ACCOUNT_TYPE_KEYS;
  readonly entryKeys = ENTRY_TYPE_KEYS;
  readonly currencyKeys = CURRENCY_KEYS;
  readonly typeOptions = MOVEMENT_TYPE_ORDER;
  readonly presets = PERIOD_PRESETS;
  readonly allAccounts = ALL_ACCOUNTS;
  readonly pageSizeOptions = [20, 50, 100];
  readonly displayedColumns = ['recordedAt', 'account', 'detail', 'amount', 'balanceAfter'];

  /** Latest local day the picker accepts. */
  readonly maxDate = new Date();

  readonly filters = signal<MovementFilters>({ account: null, period: null, types: [] });
  readonly accounts = signal<AccountResponse[]>([]);
  readonly range = new FormGroup({
    start: new FormControl<Date | null>(null),
    end: new FormControl<Date | null>(null)
  });

  readonly movements = signal<MovementResponse[]>([]);
  readonly listState = signal<ListState>('loading');
  /** Translation keys of the list and summary load errors. */
  readonly listError = signal<string | null>(null);
  readonly pageIndex = signal(0);
  readonly pageSize = signal(20);
  readonly totalElements = signal(0);

  readonly totals = signal<MovementCurrencyTotals[]>([]);
  readonly summaryState = signal<SummaryState>('loading');
  readonly summaryError = signal<string | null>(null);

  /** Translation key; set when the URL pointed to an account the API does not know. */
  readonly notice = signal<string | null>(null);

  readonly hasFilters = computed(() => hasActiveFilters(this.filters()));
  readonly currentPreset = computed<PeriodPreset | null>(() => activePreset(this.filters(), new Date()));
  readonly loading = computed(() => this.listState() === 'loading' || this.summaryState() === 'loading');

  /** Text read by screen readers when the list changes (aria-live="polite"). */
  readonly liveMessage = computed(() => {
    // Read the language so the text is recomputed when it changes.
    this.language.active();
    switch (this.listState()) {
      case 'loading':
        return this.transloco.translate('movements.live.loading');
      case 'loaded':
        return this.transloco.translate(this.totalElements() === 1 ? 'movements.live.one' : 'movements.live.many', {
          count: this.totalElements()
        });
      case 'empty':
        return this.transloco.translate('movements.live.empty');
      case 'error':
        return this.transloco.translate('movements.live.error');
    }
  });

  private pickerOpen = false;
  private listSub?: Subscription;
  private summarySub?: Subscription;

  constructor() {
    this.accountsService
      .list()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({ next: (accounts) => this.accounts.set(accounts), error: () => this.accounts.set([]) });

    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => this.onUrlChange(params));
  }

  // ---------- URL <-> filters ----------

  private onUrlChange(params: ParamMap): void {
    const parsed = parseFilters(params, new Date());
    if (!isCanonicalUrl(params, parsed)) {
      // Malformed params: clean the URL (replace, no history entry) and wait for the clean URL; nothing is sent.
      this.writeUrl(parsed);
      return;
    }
    this.filters.set(parsed);
    this.syncRangeControls(parsed);
    this.pageIndex.set(0);
    this.load();
  }

  private writeUrl(filters: MovementFilters): void {
    void this.router.navigate([], { relativeTo: this.route, queryParams: toQueryParams(filters), replaceUrl: true });
  }

  private syncRangeControls(filters: MovementFilters): void {
    const period = effectivePeriod(filters, new Date());
    this.range.setValue({ start: parseDay(period.from), end: parseDay(period.to) }, { emitEvent: false });
  }

  private updateFilters(change: Partial<MovementFilters>): void {
    this.notice.set(null);
    this.writeUrl({ ...this.filters(), ...change });
  }

  setAccount(value: string): void {
    this.updateFilters({ account: value === ALL_ACCOUNTS ? null : value });
  }

  setTypes(types: LedgerEntryType[]): void {
    this.updateFilters({ types: MOVEMENT_TYPE_ORDER.filter((t) => types.includes(t)) });
  }

  /**
   * Typed input ((dateChange) of the inputs). While the calendar is open the selection is applied on close instead.
   * An invalid or incomplete typed range stays in the field with its message, so the user can correct it.
   */
  onRangeInputChange(): void {
    if (this.pickerOpen) {
      return;
    }
    this.applyRange();
  }

  /**
   * The range picker closes once start and end are picked, or when it is dismissed (Esc, backdrop, toggle). Only a
   * complete, valid and different range is applied; in every other case the field shows the applied period again.
   */
  onPickerClosed(): void {
    this.pickerOpen = false;
    if (!this.applyRange()) {
      this.syncRangeControls(this.filters());
    }
  }

  onPickerOpened(): void {
    this.pickerOpen = true;
  }

  /**
   * Applies the range only when it is complete, valid and differs from the period in use (re-entering the default
   * period must not turn it into an explicit filter). Returns true when it navigated.
   */
  private applyRange(): boolean {
    const { start, end } = this.range.getRawValue();
    if (!start || !end || start.getTime() > end.getTime() || !this.range.valid) {
      return false;
    }
    const period: DayPeriod = { from: formatDay(start), to: formatDay(end) };
    const current = effectivePeriod(this.filters(), new Date());
    if (period.from === current.from && period.to === current.to) {
      return false;
    }
    this.updateFilters({ period });
    return true;
  }

  /** Which side of a typed range is missing (the other one set), once touched and with the calendar closed. */
  private missingSide(): 'start' | 'end' | null {
    if (this.pickerOpen) {
      return null;
    }
    const { start, end } = this.range.controls;
    if (!start.touched && !end.touched) {
      return null;
    }
    if (start.value === null && end.value !== null && !start.hasError('matDatepickerParse')) {
      return 'start';
    }
    if (end.value === null && start.value !== null && !end.hasError('matDatepickerParse')) {
      return 'end';
    }
    return null;
  }

  /** Puts the period field in error for invalid dates (default rule) and for an incomplete typed range. */
  readonly periodErrorMatcher: ErrorStateMatcher = {
    isErrorState: (control: AbstractControl | null, form: FormGroupDirective | NgForm | null): boolean =>
      !!(control && control.invalid && (control.touched || form?.submitted)) || this.missingSide() !== null
  };

  /** Translation key of the message for the period field, or null when there is no error. */
  rangeError(): string | null {
    const { start, end } = this.range.controls;
    const has = (code: string) => start.hasError(code) || end.hasError(code);
    if (has('matDatepickerParse')) {
      return 'movements.filters.errors.invalidDate';
    }
    if (has('matDatepickerMax')) {
      return 'movements.filters.errors.afterToday';
    }
    if (has('matStartDateInvalid') || has('matEndDateInvalid')) {
      return 'movements.filters.errors.fromAfterTo';
    }
    switch (this.missingSide()) {
      case 'start':
        return 'movements.filters.errors.missingFrom';
      case 'end':
        return 'movements.filters.errors.missingTo';
      default:
        return null;
    }
  }

  applyPreset(preset: PeriodPreset): void {
    this.updateFilters({ period: presetPeriod(preset, new Date()) });
  }

  clearFilters(): void {
    this.notice.set(null);
    this.writeUrl({ account: null, period: null, types: [] });
  }

  // ---------- Loading ----------

  private query(): MovementQuery {
    const filters = this.filters();
    const period: DayPeriod = effectivePeriod(filters, new Date());
    const utc = toUtcRange(period.from, period.to);
    return { accountNumber: filters.account, from: utc.from, to: utc.to, entryTypes: filters.types };
  }

  /** Reloads list and summary ("Actualizar", filter change). */
  load(): void {
    this.loadList();
    this.loadSummary();
  }

  loadList(): void {
    this.listSub?.unsubscribe();
    this.listState.set('loading');
    this.listSub = this.movementsService
      .list(this.query(), this.pageIndex(), this.pageSize())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (page) => {
          this.movements.set(page.content);
          this.totalElements.set(page.totalElements);
          this.listState.set(page.content.length === 0 ? 'empty' : 'loaded');
        },
        error: (error: HttpErrorResponse) => {
          if (this.handleUnknownAccount(error)) {
            return;
          }
          this.listError.set(keyForProblemDetail(error.error as ProblemDetail | undefined));
          this.listState.set('error');
        }
      });
  }

  loadSummary(): void {
    this.summarySub?.unsubscribe();
    this.summaryState.set('loading');
    this.summarySub = this.movementsService
      .summary(this.query())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (summary) => {
          this.totals.set(summary.totals);
          this.summaryState.set('loaded');
        },
        error: (error: HttpErrorResponse) => {
          if (this.handleUnknownAccount(error)) {
            return;
          }
          this.summaryError.set(keyForProblemDetail(error.error as ProblemDetail | undefined));
          this.summaryState.set('error');
        }
      });
  }

  /** 404 ACCOUNT_NOT_FOUND: tell the user and go back to "All accounts". Returns true when it handled the error. */
  private handleUnknownAccount(error: HttpErrorResponse): boolean {
    const problem = error.error as ProblemDetail | undefined;
    if (error.status !== 404 || problem?.errorCode !== 'ACCOUNT_NOT_FOUND' || this.filters().account === null) {
      return false;
    }
    this.notice.set(ACCOUNT_NOT_FOUND_KEY);
    this.writeUrl({ ...this.filters(), account: null });
    return true;
  }

  onPageChange(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.loadList();
  }

  // ---------- Presentation helpers ----------

  isCredit(movement: MovementResponse): boolean {
    return movement.direction === 'CREDIT';
  }

  counterparty(movement: MovementResponse): TranslationRef | null {
    return counterpartyText(movement);
  }

  netSignKind(net: string): 'positive' | 'negative' | 'zero' {
    return netSign(net);
  }

  netAmount(net: string): string {
    return withoutSign(net);
  }

  accountTypeKey(type: AccountType): string {
    return this.typeKeys[type];
  }

  entryLabelKey(type: string): string {
    return entryTypeKey(type);
  }

  trackTotals(_: number, item: MovementCurrencyTotals): string {
    return item.currency;
  }
}
