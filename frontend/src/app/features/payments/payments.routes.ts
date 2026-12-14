import { Routes } from '@angular/router';

/** Lazy-loaded routes of the payments feature (SPEC-013). `new` goes before `:id`. */
export const PAYMENTS_ROUTES: Routes = [
  {
    path: '',
    pathMatch: 'full',
    loadComponent: () => import('./pages/payment-list/payment-list.component').then((m) => m.PaymentListComponent)
  },
  {
    path: 'new',
    loadComponent: () => import('./pages/new-payment/new-payment.component').then((m) => m.NewPaymentComponent)
  },
  {
    path: ':id',
    loadComponent: () => import('./pages/payment-detail/payment-detail.component').then((m) => m.PaymentDetailComponent)
  }
];
