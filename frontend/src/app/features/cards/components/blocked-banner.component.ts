import { Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { TranslocoPipe } from '@jsverse/transloco';

/**
 * Banner of a BLOCKED card (D-017-05). A static region by default; `role="alert"` only when the status changed while
 * the user was on the page (`announce`).
 */
@Component({
  selector: 'app-card-blocked-banner',
  standalone: true,
  imports: [RouterLink, MatButtonModule, MatIconModule, TranslocoPipe],
  template: `
    <div class="hb-blocked-banner" [attr.role]="announce() ? 'alert' : 'region'"
      [attr.aria-label]="announce() ? null : ('cards.blocked.region' | transloco)">
      <mat-icon aria-hidden="true">block</mat-icon>
      <p class="hb-blocked-banner__text">{{ 'cards.blocked.message' | transloco }}</p>
      @if (showPay()) {
        <a mat-flat-button routerLink="/cards/pay" class="hb-blocked-banner__action">{{ 'cards.blocked.payNow' | transloco }}</a>
      }
    </div>
  `,
  styles: `
    .hb-blocked-banner {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 16px;
      margin-bottom: 24px;
      padding: 16px;
      border-radius: 8px;
      background: var(--mat-sys-error-container, #fdecea);
      color: var(--mat-sys-on-error-container, #410e0b);
    }

    .hb-blocked-banner__text {
      flex: 1 1 240px;
      margin: 0;
      min-width: 0;
    }

    .hb-blocked-banner__action {
      min-height: 44px;
    }
  `
})
export class CardBlockedBannerComponent {
  readonly announce = input(false);
  /** The "Pay now" link; hidden when the user is already on the payment page. */
  readonly showPay = input(true);
}
