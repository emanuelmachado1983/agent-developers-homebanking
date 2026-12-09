import { Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet, Router } from '@angular/router';
import { MatToolbarModule } from '@angular/material/toolbar';
import { MatSidenavModule } from '@angular/material/sidenav';
import { MatListModule } from '@angular/material/list';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { AuthService } from '../auth/auth.service';
import { SessionService } from '../auth/session.service';

/** App shell: app bar (logo, user name, logout) + side navigation (UI-GUIDELINES: Layout). */
@Component({
  selector: 'app-shell',
  standalone: true,
  imports: [
    RouterLink,
    RouterLinkActive,
    RouterOutlet,
    MatToolbarModule,
    MatSidenavModule,
    MatListModule,
    MatIconModule,
    MatButtonModule
  ],
  template: `
    <mat-toolbar color="primary" class="hb-toolbar">
      <mat-icon class="hb-toolbar__logo" aria-hidden="true">account_balance</mat-icon>
      <span class="hb-toolbar__title">Homebanking</span>
      <span class="hb-toolbar__spacer"></span>
      @if (session.currentUser(); as user) {
        <span class="hb-toolbar__user">{{ user.fullName }}</span>
      }
      <button mat-icon-button aria-label="Cerrar sesión" (click)="logout()" matTooltip="Cerrar sesión">
        <mat-icon>logout</mat-icon>
      </button>
    </mat-toolbar>

    <mat-sidenav-container class="hb-container">
      <mat-sidenav mode="side" opened class="hb-sidenav" [fixedInViewport]="false">
        <mat-nav-list>
          <a mat-list-item routerLink="/accounts" routerLinkActive="hb-nav-active" [routerLinkActiveOptions]="{ exact: false }">
            <mat-icon matListItemIcon>account_balance_wallet</mat-icon>
            <span matListItemTitle>Cuentas</span>
          </a>
          <a mat-list-item routerLink="/transfers" routerLinkActive="hb-nav-active" [routerLinkActiveOptions]="{ exact: true }">
            <mat-icon matListItemIcon>sync_alt</mat-icon>
            <span matListItemTitle>Transferencias</span>
          </a>
          <a mat-list-item routerLink="/transfers/new" routerLinkActive="hb-nav-active">
            <mat-icon matListItemIcon>add_circle</mat-icon>
            <span matListItemTitle>Nueva transferencia</span>
          </a>
        </mat-nav-list>
      </mat-sidenav>
      <mat-sidenav-content>
        <router-outlet />
      </mat-sidenav-content>
    </mat-sidenav-container>
  `,
  styles: `
    .hb-toolbar {
      position: sticky;
      top: 0;
      z-index: 10;
    }

    .hb-toolbar {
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

    .hb-toolbar__logo {
      margin-right: 8px;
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
    }

    .hb-container {
      height: calc(100vh - 64px);
    }

    .hb-sidenav {
      width: 240px;
    }

    .hb-nav-active {
      background: var(--mat-sys-secondary-container, #e0e0e0);
    }

    @media (max-width: 768px) {
      .hb-sidenav {
        width: 56px;
      }

      ::ng-deep .hb-sidenav .mat-mdc-list-item {
        min-height: 48px;
        min-width: 48px;
      }

      ::ng-deep .hb-sidenav .mat-mdc-list-item-unscoped-content {
        display: none;
      }
    }
  `
})
export class ShellComponent {
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);
  readonly session = inject(SessionService);

  logout(): void {
    this.authService.logout();
    this.router.navigate(['/login']);
  }
}
