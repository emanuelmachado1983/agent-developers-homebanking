import { Component, computed, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { TranslocoPipe } from '@jsverse/transloco';
import { CardStatus } from '../../../core/api/models';

/**
 * The drawn card: app name, "Credit", masked number, currency and status. No full number, CVV, expiry or holder
 * (none exists). The decoration is `aria-hidden`; the panel has an accessible name.
 */
@Component({
  selector: 'app-card-visual',
  standalone: true,
  imports: [MatIconModule, TranslocoPipe],
  template: `
    <div class="hb-card-visual" role="group"
      [attr.aria-label]="'cards.card.ariaLabel' | transloco: { last4: last4(), status: (statusKey() | transloco) }"
      [class.hb-card-visual--blocked]="status() === 'BLOCKED'">
      <span class="hb-card-visual__deco hb-card-visual__deco--one" aria-hidden="true"></span>
      <span class="hb-card-visual__deco hb-card-visual__deco--two" aria-hidden="true"></span>
      <div class="hb-card-visual__top">
        <span class="hb-card-visual__brand">
          <mat-icon aria-hidden="true">account_balance</mat-icon>
          Homebanking
        </span>
        <span class="hb-card-visual__type">{{ 'cards.card.credit' | transloco }}</span>
      </div>
      <p class="hb-card-visual__number" aria-hidden="true">•••• {{ last4() }}</p>
      <div class="hb-card-visual__bottom">
        <span class="hb-card-visual__currency" aria-hidden="true">ARS</span>
        <span class="hb-card-visual__status" [class.hb-card-visual__status--blocked]="status() === 'BLOCKED'">
          <mat-icon aria-hidden="true">{{ status() === 'BLOCKED' ? 'block' : 'check_circle' }}</mat-icon>
          {{ statusKey() | transloco }}
        </span>
      </div>
    </div>
  `,
  styles: `
    :host {
      display: block;
      width: 100%;
      max-width: 360px;
    }

    .hb-card-visual {
      position: relative;
      overflow: hidden;
      aspect-ratio: 1.586;
      display: flex;
      flex-direction: column;
      justify-content: space-between;
      padding: 16px;
      border-radius: 16px;
      background: var(--mat-sys-primary, #1f4e8c);
      color: var(--mat-sys-on-primary, #ffffff);
      box-shadow: 0 2px 8px rgba(0, 0, 0, 0.25);
    }

    .hb-card-visual--blocked {
      background: var(--mat-sys-on-surface-variant, #44474f);
      color: var(--mat-sys-surface, #ffffff);
    }

    .hb-card-visual__deco {
      position: absolute;
      border-radius: 50%;
      background: currentColor;
      opacity: 0.08;
      pointer-events: none;
    }

    .hb-card-visual__deco--one {
      width: 200px;
      height: 200px;
      right: -64px;
      top: -80px;
    }

    .hb-card-visual__deco--two {
      width: 160px;
      height: 160px;
      right: 24px;
      bottom: -96px;
    }

    .hb-card-visual__top,
    .hb-card-visual__bottom {
      position: relative;
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 8px;
    }

    .hb-card-visual__brand {
      display: inline-flex;
      align-items: center;
      gap: 8px;
      font-weight: 500;
    }

    .hb-card-visual__type {
      font-size: 0.875rem;
      letter-spacing: 0.04em;
      text-transform: uppercase;
    }

    .hb-card-visual__number {
      position: relative;
      margin: 0;
      font-size: 1.5rem;
      letter-spacing: 0.12em;
      font-variant-numeric: tabular-nums;
    }

    .hb-card-visual__currency {
      font-weight: 500;
    }

    .hb-card-visual__status {
      display: inline-flex;
      align-items: center;
      gap: 4px;
      padding: 4px 12px;
      border-radius: 16px;
      font-size: 0.875rem;
      font-weight: 500;
      background: var(--mat-sys-surface, #ffffff);
      color: var(--hb-credit-color, #1e7e34);
    }

    .hb-card-visual__status--blocked {
      color: var(--hb-debit-color, #b3261e);
    }

    .hb-card-visual__status mat-icon {
      font-size: 18px;
      width: 18px;
      height: 18px;
    }
  `
})
export class CardVisualComponent {
  readonly last4 = input.required<string>();
  readonly status = input.required<CardStatus>();

  readonly statusKey = computed(() => `cards.status.${this.status()}`);
}
