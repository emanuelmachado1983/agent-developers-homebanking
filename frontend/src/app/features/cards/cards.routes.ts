import { Routes } from '@angular/router';

/** Lazy-loaded routes of the cards feature (SPEC-017). Fixed paths go before the parametrised ones. */
export const CARDS_ROUTES: Routes = [
  {
    path: '',
    pathMatch: 'full',
    loadComponent: () => import('./pages/card-home/card-home.component').then((m) => m.CardHomeComponent)
  },
  {
    path: 'purchases/new',
    loadComponent: () => import('./pages/new-purchase/new-purchase.component').then((m) => m.NewPurchaseComponent)
  },
  {
    path: 'statements/:number',
    loadComponent: () => import('./pages/statement-detail/statement-detail.component').then((m) => m.StatementDetailComponent)
  },
  {
    path: 'pay',
    loadComponent: () => import('./pages/pay/pay.component').then((m) => m.PayComponent)
  },
  {
    path: 'payments/:id',
    loadComponent: () =>
      import('./pages/card-payment-detail/card-payment-detail.component').then((m) => m.CardPaymentDetailComponent)
  }
];
