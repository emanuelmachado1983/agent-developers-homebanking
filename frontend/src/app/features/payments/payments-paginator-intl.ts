import { Injectable } from '@angular/core';
import { TranslatedPaginatorIntl } from '../../core/i18n/material-intl';

/** Paginator of the payments list ("Payments per page"). Lives here so it loads with the lazy feature. */
@Injectable()
export class PaymentsPaginatorIntl extends TranslatedPaginatorIntl {
  protected override get itemsPerPageKey(): string {
    return 'material.paginator.itemsPerPagePayments';
  }
}
