import { Injectable } from '@angular/core';
import { TranslatedPaginatorIntl } from '../../core/i18n/material-intl';

/** Paginator of the purchases and statements lists. Lives here so it loads with the lazy feature. */
@Injectable()
export class CardsPaginatorIntl extends TranslatedPaginatorIntl {
  protected override get itemsPerPageKey(): string {
    return 'material.paginator.itemsPerPageCards';
  }
}
