import { Routes } from '@angular/router';

/** Lazy-loaded routes of the fixed deposits feature (SPEC-011). `new` goes before `:id`. */
export const FIXED_DEPOSITS_ROUTES: Routes = [
  {
    path: '',
    pathMatch: 'full',
    loadComponent: () => import('./pages/fixed-deposit-list/fixed-deposit-list.component').then((m) => m.FixedDepositListComponent)
  },
  {
    path: 'new',
    loadComponent: () => import('./pages/new-fixed-deposit/new-fixed-deposit.component').then((m) => m.NewFixedDepositComponent)
  },
  {
    path: ':id',
    loadComponent: () => import('./pages/fixed-deposit-detail/fixed-deposit-detail.component').then((m) => m.FixedDepositDetailComponent)
  }
];
