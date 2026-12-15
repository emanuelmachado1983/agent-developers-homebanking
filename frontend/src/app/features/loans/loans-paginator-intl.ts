import { Injectable } from '@angular/core';
import { TranslatedPaginatorIntl } from '../../core/i18n/material-intl';

/** Paginator of the loans list ("Loans per page"). Lives here so it loads with the lazy feature. */
@Injectable()
export class LoansPaginatorIntl extends TranslatedPaginatorIntl {
  protected override get itemsPerPageKey(): string {
    return 'material.paginator.itemsPerPageLoans';
  }
}
