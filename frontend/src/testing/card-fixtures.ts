import {
  CardLastStatement,
  CardPaymentResponse,
  CardPaymentStatus,
  CardResponse,
  Merchant,
  Page,
  PurchaseListItem,
  PurchaseResponse,
  StatementResponse
} from '../app/core/api/models';

export function card(overrides: Partial<CardResponse> = {}): CardResponse {
  return {
    id: 'card-1',
    last4: '1234',
    currency: 'ARS',
    status: 'ACTIVE',
    creditLimit: '500000.00',
    debt: '31500.00',
    availableCredit: '468500.00',
    unbilledAmount: '20000.00',
    issuedAt: '2026-12-01T10:00:00Z',
    currentPeriodStart: '2026-12-10T10:00:00Z',
    nextClosingAt: '2027-01-09T10:00:00Z',
    lastStatement: null,
    ...overrides
  };
}

export function lastStatement(overrides: Partial<CardLastStatement> = {}): CardLastStatement {
  return {
    number: 2,
    closingAt: '2026-12-10T10:00:00Z',
    dueAt: '2099-12-20T10:00:00Z',
    totalBalance: '11500.00',
    minimumPayment: '2300.00',
    paidSinceClosing: '0.00',
    outstanding: '11500.00',
    minimumCovered: false,
    ...overrides
  };
}

export const MERCHANTS: Merchant[] = [
  { id: 'casa-bistro', name: 'Casa Bistro', category: 'RESTAURANT' },
  { id: 'pixel-store', name: 'Pixel Store', category: 'ELECTRONICS' },
  { id: 'urban-market', name: 'Urban Market', category: 'SUPERMARKET' }
];

export function purchase(overrides: Partial<PurchaseResponse> = {}): PurchaseResponse {
  return {
    id: 'pu-1',
    merchantId: 'urban-market',
    merchantName: 'Urban Market',
    merchantCategory: 'SUPERMARKET',
    amount: '1000.00',
    installments: 3,
    createdAt: '2026-12-12T12:00:00Z',
    installmentRows: [
      { number: 1, amount: '333.33', statementNumber: 3 },
      { number: 2, amount: '333.33', statementNumber: null },
      { number: 3, amount: '333.34', statementNumber: null }
    ],
    ...overrides
  };
}

export function purchaseItem(overrides: Partial<PurchaseResponse> & { billedInstallments?: number } = {}): PurchaseListItem {
  return { ...purchase(overrides), billedInstallments: overrides.billedInstallments ?? 1 };
}

export function statement(overrides: Partial<StatementResponse> = {}): StatementResponse {
  return {
    cardId: 'card-1',
    number: 2,
    periodStart: '2026-11-10T10:00:00Z',
    closingAt: '2026-12-10T10:00:00Z',
    dueAt: '2026-12-20T10:00:00Z',
    previousBalance: '11500.00',
    payments: '5000.00',
    interest: '433.33',
    charges: '10000.00',
    totalBalance: '16933.33',
    minimumPayment: '3386.67',
    ...overrides
  };
}

export function cardPayment(status: CardPaymentStatus, overrides: Partial<CardPaymentResponse> = {}): CardPaymentResponse {
  return {
    id: 'cp-1',
    cardId: 'card-1',
    accountNumber: '0000000001',
    amount: '11500.00',
    status,
    failureReason: null,
    createdAt: '2026-12-14T10:00:00Z',
    completedAt: null,
    ...overrides
  };
}

export function pageOf<T>(content: T[], overrides: Partial<Page<T>> = {}): Page<T> {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: content.length ? 1 : 0, ...overrides };
}
