import { Routes } from '@angular/router';
import { authGuard } from './core/auth/auth.guard';
import { ShellComponent } from './core/layout/shell.component';

export const routes: Routes = [
  {
    path: 'register',
    loadComponent: () => import('./features/auth/pages/register/register.component').then((m) => m.RegisterComponent)
  },
  {
    path: 'login',
    loadComponent: () => import('./features/auth/pages/login/login.component').then((m) => m.LoginComponent)
  },
  {
    path: '',
    component: ShellComponent,
    canActivate: [authGuard],
    children: [
      {
        path: 'accounts',
        loadComponent: () => import('./features/accounts/pages/account-list/account-list.component').then((m) => m.AccountListComponent)
      },
      {
        path: 'accounts/:number',
        loadComponent: () => import('./features/accounts/pages/account-detail/account-detail.component').then((m) => m.AccountDetailComponent)
      },
      {
        path: 'movements',
        loadComponent: () => import('./features/movements/pages/movements/movements.component').then((m) => m.MovementsComponent)
      },
      {
        path: 'transfers/new',
        loadComponent: () => import('./features/transfers/pages/new-transfer/new-transfer.component').then((m) => m.NewTransferComponent)
      },
      {
        path: 'transfers/:id',
        loadComponent: () => import('./features/transfers/pages/transfer-status/transfer-status.component').then((m) => m.TransferStatusComponent)
      },
      {
        path: 'transfers',
        loadComponent: () => import('./features/transfers/pages/transfer-list/transfer-list.component').then((m) => m.TransferListComponent)
      },
      {
        path: 'fixed-deposits',
        loadChildren: () => import('./features/fixed-deposits/fixed-deposits.routes').then((m) => m.FIXED_DEPOSITS_ROUTES)
      },
      {
        path: 'payments',
        loadChildren: () => import('./features/payments/payments.routes').then((m) => m.PAYMENTS_ROUTES)
      },
      {
        path: 'loans',
        loadChildren: () => import('./features/loans/loans.routes').then((m) => m.LOANS_ROUTES)
      },
      {
        path: 'cards',
        loadChildren: () => import('./features/cards/cards.routes').then((m) => m.CARDS_ROUTES)
      },
      { path: '', pathMatch: 'full', redirectTo: 'accounts' }
    ]
  },
  { path: '**', redirectTo: 'login' }
];
