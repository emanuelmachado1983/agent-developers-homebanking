import { Injectable, inject } from '@angular/core';
import { MatDatepickerIntl } from '@angular/material/datepicker';
import { MatPaginatorIntl } from '@angular/material/paginator';
import { MatStepperIntl } from '@angular/material/stepper';
import { TranslocoService } from '@jsverse/transloco';
import { switchMap } from 'rxjs';

/** Emits (and calls `apply`) each time the active language and its translations are ready. */
function onLanguageChange(transloco: TranslocoService, apply: () => void): void {
  transloco.langChanges$.pipe(switchMap((lang) => transloco.load(lang))).subscribe(() => apply());
}

/** Material paginator texts from the translation files; follows the active language. */
@Injectable()
export class TranslatedPaginatorIntl extends MatPaginatorIntl {
  protected readonly transloco = inject(TranslocoService);
  /** Getter (not a field) so subclasses can override it before the base constructor runs `refresh`. */
  protected get itemsPerPageKey(): string {
    return 'material.paginator.itemsPerPage';
  }

  constructor() {
    super();
    onLanguageChange(this.transloco, () => this.refresh());
  }

  protected refresh(): void {
    const t = (key: string) => this.transloco.translate(key);
    this.itemsPerPageLabel = t(this.itemsPerPageKey);
    this.nextPageLabel = t('material.paginator.nextPage');
    this.previousPageLabel = t('material.paginator.previousPage');
    this.firstPageLabel = t('material.paginator.firstPage');
    this.lastPageLabel = t('material.paginator.lastPage');
    this.getRangeLabel = (page: number, pageSize: number, length: number): string => {
      if (length === 0 || pageSize === 0) {
        return this.transloco.translate('material.paginator.rangeEmpty', { length });
      }
      const start = page * pageSize;
      const end = Math.min(start + pageSize, length);
      return this.transloco.translate('material.paginator.range', { start: start + 1, end, length });
    };
    this.changes.next();
  }
}

/** Paginator of the transfers list ("Transfers per page"). */
@Injectable()
export class TransfersPaginatorIntl extends TranslatedPaginatorIntl {
  protected override get itemsPerPageKey(): string {
    return 'material.paginator.itemsPerPageTransfers';
  }
}

/** Material stepper screen-reader texts. */
@Injectable()
export class TranslatedStepperIntl extends MatStepperIntl {
  private readonly transloco = inject(TranslocoService);

  constructor() {
    super();
    onLanguageChange(this.transloco, () => {
      this.optionalLabel = this.transloco.translate('material.stepper.optional');
      this.completedLabel = this.transloco.translate('material.stepper.completed');
      this.editableLabel = this.transloco.translate('material.stepper.editable');
      this.changes.next();
    });
  }
}

/** Material date picker labels. */
@Injectable()
export class TranslatedDatepickerIntl extends MatDatepickerIntl {
  private readonly transloco = inject(TranslocoService);

  constructor() {
    super();
    onLanguageChange(this.transloco, () => {
      const t = (key: string) => this.transloco.translate(`material.datepicker.${key}`);
      this.calendarLabel = t('calendar');
      this.openCalendarLabel = t('openCalendar');
      this.closeCalendarLabel = t('closeCalendar');
      this.prevMonthLabel = t('prevMonth');
      this.nextMonthLabel = t('nextMonth');
      this.prevYearLabel = t('prevYear');
      this.nextYearLabel = t('nextYear');
      this.prevMultiYearLabel = t('prevMultiYear');
      this.nextMultiYearLabel = t('nextMultiYear');
      this.switchToMonthViewLabel = t('switchToMonthView');
      this.switchToMultiYearViewLabel = t('switchToMultiYearView');
      this.startDateLabel = t('startDate');
      this.endDateLabel = t('endDate');
      this.comparisonDateLabel = t('comparisonDate');
      this.changes.next();
    });
  }
}
