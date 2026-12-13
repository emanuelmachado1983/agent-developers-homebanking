import { Injectable } from '@angular/core';
import { TranslatedPaginatorIntl } from '../../core/i18n/material-intl';

/** Paginator of the fixed deposits list ("Fixed deposits per page"). Lives here so it loads with the lazy feature. */
@Injectable()
export class FixedDepositsPaginatorIntl extends TranslatedPaginatorIntl {
  protected override get itemsPerPageKey(): string {
    return 'material.paginator.itemsPerPageFixedDeposits';
  }
}
