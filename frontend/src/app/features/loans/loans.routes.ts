import { Routes } from '@angular/router';

/** Lazy-loaded routes of the loans feature (SPEC-015). `new` goes before `:id`. */
export const LOANS_ROUTES: Routes = [
  {
    path: '',
    pathMatch: 'full',
    loadComponent: () => import('./pages/loan-list/loan-list.component').then((m) => m.LoanListComponent)
  },
  {
    path: 'new',
    loadComponent: () => import('./pages/new-loan/new-loan.component').then((m) => m.NewLoanComponent)
  },
  {
    path: ':id',
    loadComponent: () => import('./pages/loan-detail/loan-detail.component').then((m) => m.LoanDetailComponent)
  }
];
