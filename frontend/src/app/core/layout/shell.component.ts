import { BreakpointObserver } from '@angular/cdk/layout';
import { Component, ElementRef, computed, effect, inject, signal, untracked, viewChild, viewChildren } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterOutlet } from '@angular/router';
import { MatToolbarModule } from '@angular/material/toolbar';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatListModule } from '@angular/material/list';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { TranslocoPipe } from '@jsverse/transloco';
import { filter, map } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { SessionService } from '../auth/session.service';
import { LanguageSwitcherComponent } from '../i18n/language-switcher.component';

/** Screens up to this width get a bottom navigation bar instead of the side navigation. */
export const MOBILE_NAV_QUERY = '(max-width: 768px)';

export interface NavItem {
  readonly path: string;
  /** Translation key of the label. */
  readonly labelKey: string;
  readonly icon: string;
}

export const NAV_ITEMS: readonly NavItem[] = [
  { path: '/accounts', labelKey: 'layout.nav.accounts', icon: 'account_balance_wallet' },
  { path: '/movements', labelKey: 'layout.nav.movements', icon: 'receipt_long' },
  { path: '/transfers', labelKey: 'layout.nav.transfers', icon: 'sync_alt' },
  { path: '/transfers/new', labelKey: 'layout.nav.newTransfer', icon: 'add_circle' },
  { path: '/payments', labelKey: 'layout.nav.payments', icon: 'receipt' },
  { path: '/fixed-deposits', labelKey: 'layout.nav.fixedDeposits', icon: 'savings' },
  { path: '/loans', labelKey: 'layout.nav.loans', icon: 'request_quote' },
  { path: '/cards', labelKey: 'layout.nav.cards', icon: 'credit_card' }
];

/** Path used for the "More" entry of the bottom bar: it stands for the items in its menu (D-015-01). */
export const MORE_PATH = '/more';

/** Items that live in the "More" menu of the bottom bar (mobile). */
export const MORE_NAV_ITEMS: readonly NavItem[] = NAV_ITEMS.filter((item) => item.path === '/fixed-deposits' || item.path === '/loans' || item.path === '/cards');

export const MORE_NAV_ITEM: NavItem = { path: MORE_PATH, labelKey: 'layout.nav.more', icon: 'more_horiz' };

/**
 * Bottom bar (mobile): five items. "New transfer" is reached from the transfers list (D-013-01); fixed deposits and
 * loans are in the "More" menu (D-015-01).
 */
export const BOTTOM_NAV_ITEMS: readonly NavItem[] = [
  ...NAV_ITEMS.filter((item) => item.path !== '/transfers/new' && !MORE_NAV_ITEMS.includes(item)),
  MORE_NAV_ITEM
];

/** Path of the nav item that represents `url` (query string and fragment ignored), or null. */
export function activeNavPath(url: string, mobile = false): string | null {
  const path = url.split(/[?#]/)[0];
  // On mobile there is no "New transfer" item: /transfers/new belongs to "Transfers".
  if (!mobile && (path === '/transfers/new' || path.startsWith('/transfers/new/'))) {
    return '/transfers/new';
  }
  if (path === '/payments' || path.startsWith('/payments/')) {
    return '/payments';
  }
  if (path === '/transfers' || path.startsWith('/transfers/')) {
    return '/transfers';
  }
  if (path === '/fixed-deposits' || path.startsWith('/fixed-deposits/')) {
    return mobile ? MORE_PATH : '/fixed-deposits';
  }
  if (path === '/loans' || path.startsWith('/loans/')) {
    return mobile ? MORE_PATH : '/loans';
  }
  if (path === '/cards' || path.startsWith('/cards/')) {
    return mobile ? MORE_PATH : '/cards';
  }
  if (path === '/movements' || path.startsWith('/movements/')) {
    return '/movements';
  }
  if (path === '/accounts' || path.startsWith('/accounts/')) {
    return '/accounts';
  }
  return null;
}

/**
 * App shell: app bar (logo, user name, logout) + navigation (UI-GUIDELINES: Layout).
 * Desktop: side navigation. Mobile/tablet (≤ 768 px): bottom navigation bar with visible labels.
 */
@Component({
  selector: 'app-shell',
  standalone: true,
  imports: [
    RouterLink,
    RouterOutlet,
    MatToolbarModule,
    MatSidenavModule,
    MatListModule,
    MatIconModule,
    MatButtonModule,
    LanguageSwitcherComponent,
    TranslocoPipe
  ],
  template: `
    <mat-toolbar color="primary" class="hb-toolbar">
      <mat-icon class="hb-toolbar__logo" aria-hidden="true">account_balance</mat-icon>
      <span class="hb-toolbar__title">Homebanking</span>
      <span class="hb-toolbar__spacer"></span>
      @if (session.currentUser(); as user) {
        <span class="hb-toolbar__user">{{ user.fullName }}</span>
      }
      <app-language-switcher class="hb-toolbar__lang" />
      <button mat-icon-button [attr.aria-label]="'layout.logout' | transloco" (click)="logout()">
        <mat-icon>logout</mat-icon>
      </button>
    </mat-toolbar>

    <mat-sidenav-container class="hb-container">
      @if (!isMobile()) {
        <mat-sidenav mode="side" opened class="hb-sidenav">
          <nav [attr.aria-label]="'layout.nav.label' | transloco">
            <mat-nav-list>
              @for (item of navItems; track item.path) {
                <a mat-list-item [routerLink]="item.path" [class.hb-nav-active]="activePath() === item.path"
                  [activated]="activePath() === item.path">
                  <mat-icon matListItemIcon aria-hidden="true">{{ item.icon }}</mat-icon>
                  <span matListItemTitle>{{ item.labelKey | transloco }}</span>
                </a>
              }
            </mat-nav-list>
          </nav>
        </mat-sidenav>
      }
      <mat-sidenav-content>
        <main>
          <router-outlet />
        </main>
      </mat-sidenav-content>
    </mat-sidenav-container>

    @if (isMobile()) {
      <nav class="hb-bottom-nav" [attr.aria-label]="'layout.nav.label' | transloco">
        @for (item of bottomNavItems; track item.path) {
          @if (item.path === morePath) {
            <button type="button" class="hb-bottom-nav__item hb-bottom-nav__more" #moreButton
              [class.hb-bottom-nav__item--active]="activePath() === item.path" aria-haspopup="menu"
              [attr.aria-current]="activePath() === item.path ? 'page' : null"
              [attr.aria-expanded]="moreOpen()" [attr.aria-controls]="moreOpen() ? 'hb-more-menu' : null" (click)="toggleMore()">
              <span class="hb-bottom-nav__indicator">
                <mat-icon aria-hidden="true">{{ item.icon }}</mat-icon>
              </span>
              <span class="hb-bottom-nav__label">{{ item.labelKey | transloco }}</span>
            </button>
          } @else {
          <a class="hb-bottom-nav__item" [routerLink]="item.path" [class.hb-bottom-nav__item--active]="activePath() === item.path"
            [attr.aria-current]="activePath() === item.path ? 'page' : null">
            <span class="hb-bottom-nav__indicator">
              <mat-icon aria-hidden="true">{{ item.icon }}</mat-icon>
            </span>
            <span class="hb-bottom-nav__label">{{ item.labelKey | transloco }}</span>
          </a>
          }
        }
        @if (moreOpen()) {
          <div class="hb-more-backdrop" (click)="closeMore(false)" aria-hidden="true"></div>
          <div id="hb-more-menu" class="hb-more-menu" role="menu" [attr.aria-label]="'layout.nav.moreMenu' | transloco"
            (keydown)="onMoreKeydown($event)">
            @for (item of moreItems; track item.path) {
              <a #moreItem role="menuitem" class="hb-more-item" [routerLink]="item.path"
                [attr.aria-current]="sectionPath() === item.path ? 'page' : null"
                [class.hb-more-active]="sectionPath() === item.path" (click)="closeMore(false)">
                <mat-icon aria-hidden="true">{{ item.icon }}</mat-icon>
                <span>{{ item.labelKey | transloco }}</span>
              </a>
            }
          </div>
        }
      </nav>
    }
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      height: 100vh;
      height: 100dvh;
    }

    .hb-toolbar {
      flex: none;
      z-index: 10;
      background: var(--mat-sys-primary);
      color: var(--mat-sys-on-primary);
    }

    .hb-toolbar .mat-mdc-icon-button,
    .hb-toolbar .mat-mdc-icon-button .mat-icon {
      color: var(--mat-sys-on-primary, #ffffff);
      --mdc-icon-button-icon-color: var(--mat-sys-on-primary, #ffffff);
      --mat-icon-button-icon-color: var(--mat-sys-on-primary, #ffffff);
      --mat-icon-button-state-layer-color: var(--mat-sys-on-primary, #ffffff);
      --mat-icon-button-ripple-color: rgba(255, 255, 255, 0.2);
    }

    .hb-toolbar__lang {
      margin-right: 8px;
      flex: none;
      --hb-lang-active-bg: var(--mat-sys-on-primary, #ffffff);
      --hb-lang-active-fg: var(--mat-sys-primary, #1f4e8c);
    }

    .hb-toolbar__logo {
      margin-right: 8px;
      flex: none;
    }

    .hb-toolbar__title {
      font-size: 1.25rem;
      font-weight: 500;
    }

    .hb-toolbar__spacer {
      flex: 1 1 auto;
    }

    .hb-toolbar__user {
      margin-right: 16px;
      font-size: 0.9rem;
      min-width: 0;
      overflow-wrap: anywhere;
      white-space: normal;
      line-height: 1.2;
    }

    .hb-toolbar__spacer {
      min-width: 16px;
    }

    @media (max-width: 480px) {
      .hb-toolbar__title {
        font-size: 1.125rem;
      }

      .hb-toolbar__user {
        margin-right: 8px;
        font-size: 0.8125rem;
        text-align: right;
      }
    }

    .hb-container {
      flex: 1 1 auto;
      min-height: 0;
    }

    .hb-sidenav {
      width: 240px;
    }

    /* The sidenav clips anything outside it: draw the focus ring inside the item. */
    .hb-sidenav .mat-mdc-list-item:focus-visible {
      outline: 3px solid var(--mat-sys-primary, #1f4e8c);
      outline-offset: -3px;
    }

    .hb-nav-active {
      background: var(--mat-sys-secondary-container, #e0e0e0);
    }

    .hb-bottom-nav {
      flex: none;
      display: flex;
      align-items: stretch;
      background: var(--mat-sys-surface-container, #eef0f6);
      border-top: 1px solid var(--mat-sys-outline-variant, #c4c6d0);
      padding-bottom: env(safe-area-inset-bottom);
    }

    .hb-bottom-nav__item {
      flex: 1 1 0;
      min-width: 0;
      min-height: 64px;
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      gap: 4px;
      padding: 8px 4px;
      color: var(--mat-sys-on-surface-variant, #44474f);
      text-decoration: none;
      text-align: center;
    }

    button.hb-bottom-nav__item {
      border: 0;
      background: transparent;
      font: inherit;
      cursor: pointer;
    }

    .hb-bottom-nav {
      position: relative;
    }

    .hb-more-backdrop {
      position: fixed;
      inset: 0;
      z-index: 19;
    }

    .hb-more-menu {
      position: absolute;
      right: 8px;
      bottom: 100%;
      z-index: 20;
      min-width: 200px;
      padding: 8px 0;
      border-radius: 12px;
      background: var(--mat-sys-surface-container, #eef0f6);
      box-shadow: 0 4px 16px rgba(0, 0, 0, 0.25);
    }

    .hb-more-item {
      display: flex;
      align-items: center;
      gap: 16px;
      min-height: 48px;
      padding: 0 16px;
      color: var(--mat-sys-on-surface, #1a1b20);
      text-decoration: none;
    }

    .hb-more-item:hover {
      background: var(--mat-sys-surface-container-high, #e2e4ea);
    }

    .hb-more-item:focus-visible {
      outline: 3px solid var(--mat-sys-primary, #1f4e8c);
      outline-offset: -3px;
    }

    .hb-more-active {
      font-weight: 700;
      background: var(--mat-sys-secondary-container, #dae2f9);
    }

    .hb-bottom-nav__item:focus-visible {
      outline: 3px solid var(--mat-sys-primary, #1f4e8c);
      outline-offset: -3px;
    }

    .hb-bottom-nav__indicator {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 64px;
      height: 32px;
      border-radius: 16px;
    }

    .hb-bottom-nav__label {
      font-size: 0.75rem;
      line-height: 1rem;
      font-weight: 500;
    }

    .hb-bottom-nav__item--active {
      color: var(--mat-sys-on-surface, #1a1b20);
    }

    .hb-bottom-nav__item--active .hb-bottom-nav__indicator {
      background: var(--mat-sys-secondary-container, #dae2f9);
      color: var(--mat-sys-on-secondary-container, #131c2b);
    }

    .hb-bottom-nav__item--active .hb-bottom-nav__label {
      font-weight: 700;
    }

    /* Five items at 360 px: 72 px each. Smaller labels and no side padding so every label stays whole. */
    @media (max-width: 400px) {
      .hb-bottom-nav__item {
        padding: 8px 0;
      }

      .hb-bottom-nav__indicator {
        width: 100%;
        max-width: 64px;
      }

      .hb-bottom-nav__label {
        font-size: 0.6875rem;
        letter-spacing: -0.01em;
        max-width: 100%;
      }

      .hb-bottom-nav__item--active .hb-bottom-nav__label {
        font-weight: 600;
      }
    }
  `
})
export class ShellComponent {
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  readonly session = inject(SessionService);
  readonly navItems = NAV_ITEMS;
  readonly bottomNavItems = BOTTOM_NAV_ITEMS;
  readonly moreItems = MORE_NAV_ITEMS;
  readonly morePath = MORE_PATH;

  readonly isMobile = toSignal(
    inject(BreakpointObserver).observe(MOBILE_NAV_QUERY).pipe(map((state) => state.matches)),
    { initialValue: false }
  );

  private readonly currentUrl = toSignal(
    this.router.events.pipe(
      filter((event): event is NavigationEnd => event instanceof NavigationEnd),
      map((event) => event.urlAfterRedirects)
    ),
    { initialValue: this.router.url }
  );

  /** Nav item marked as current page: the status screen /transfers/:id belongs to the transfers item. */
  readonly activePath = computed(() => activeNavPath(this.currentUrl(), this.isMobile()));

  readonly moreOpen = signal(false);
  private readonly moreButton = viewChild<ElementRef<HTMLButtonElement>>('moreButton');
  private readonly moreItemLinks = viewChildren<ElementRef<HTMLAnchorElement>>('moreItem');

  constructor() {
    // Opening the menu puts the focus on its first item.
    effect(() => {
      if (this.moreOpen()) {
        this.moreItemLinks()[0]?.nativeElement.focus();
      }
    });
    // Any navigation (links, browser Back) closes the menu.
    effect(() => {
      this.currentUrl();
      untracked(() => this.moreOpen.set(false));
    });
  }

  toggleMore(): void {
    this.moreOpen.update((open) => !open);
  }

  /** Closes the menu; `restoreFocus` returns the focus to the "More" button (Escape). */
  closeMore(restoreFocus: boolean): void {
    this.moreOpen.set(false);
    if (restoreFocus) {
      this.moreButton()?.nativeElement.focus();
    }
  }

  onMoreKeydown(event: KeyboardEvent): void {
    const links = this.moreItemLinks().map((ref) => ref.nativeElement);
    const index = links.indexOf(document.activeElement as HTMLAnchorElement);
    if (event.key === 'Escape' || event.key === 'Tab') {
      event.preventDefault();
      this.closeMore(true);
    } else if (event.key === 'ArrowDown') {
      event.preventDefault();
      links[(index + 1) % links.length]?.focus();
    } else if (event.key === 'Home') {
      event.preventDefault();
      links[0]?.focus();
    } else if (event.key === 'End') {
      event.preventDefault();
      links[links.length - 1]?.focus();
    } else if (event.key === 'ArrowUp') {
      event.preventDefault();
      links[(index - 1 + links.length) % links.length]?.focus();
    }
  }

  /** The section of the current page as on desktop (used to mark the item in the "More" menu). */
  readonly sectionPath = computed(() => activeNavPath(this.currentUrl(), false));

  logout(): void {
    this.authService.logout();
    this.router.navigate(['/login']);
  }
}
