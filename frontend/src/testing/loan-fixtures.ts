import { HttpErrorResponse } from '@angular/common/http';
import {
  AccountResponse,
  InstallmentStatus,
  LoanInstallment,
  LoanOfferResponse,
  LoanQuoteResponse,
  LoanResponse,
  LoanStatus
} from '../app/core/api/models';

export const ARS_ACCOUNT: AccountResponse = {
  accountNumber: '0000000001',
  type: 'CAJA_AHORRO',
  currency: 'ARS',
  balance: '500000.00',
  status: 'ACTIVE',
  openedAt: '2026-01-01T00:00:00Z'
};

export const USD_ACCOUNT: AccountResponse = {
  accountNumber: '0000000002',
  type: 'CUENTA_CORRIENTE',
  currency: 'USD',
  balance: '1000.00',
  status: 'ACTIVE',
  openedAt: '2026-01-01T00:00:00Z'
};

export const OFFER: LoanOfferResponse = {
  currency: 'ARS',
  terms: [6, 12, 18, 24, 36],
  rates: [
    { termMonths: 6, annualRate: '60.00' },
    { termMonths: 12, annualRate: '65.00' },
    { termMonths: 18, annualRate: '68.00' },
    { termMonths: 24, annualRate: '70.00' },
    { termMonths: 36, annualRate: '75.00' }
  ],
  minimumAmount: '10000.00',
  maximumAmount: '1000000.00'
};

export function quoteFor(amount: string, termMonths = 6): LoanQuoteResponse {
  return {
    currency: 'ARS',
    amount,
    termMonths,
    annualRate: '60.00',
    installmentAmount: '1850.50',
    totalInterest: '1103.00',
    totalAmount: '11103.00',
    installments: Array.from({ length: termMonths }, (_, i) => ({
      number: i + 1,
      amount: '1850.50',
      principal: '1666.67',
      interest: '183.83',
      balanceAfter: `${(termMonths - i - 1) * 1666}.00`
    }))
  };
}

export function installment(number: number, status: InstallmentStatus, overrides: Partial<LoanInstallment> = {}): LoanInstallment {
  return {
    number,
    amount: '1850.50',
    principal: '1666.67',
    interest: '183.83',
    balanceAfter: '8333.33',
    dueAt: '2027-01-10T10:00:00Z',
    status,
    overdue: status === 'OVERDUE',
    attempts: 0,
    lastFailureReason: null,
    paidAt: status === 'PAID' ? '2027-01-10T10:05:00Z' : null,
    ...overrides
  };
}

/** A 6-month loan; the schedule depends on the status (plan only for PENDING / FAILED, as the API sends it). */
export function loan(status: LoanStatus, overrides: Partial<LoanResponse> = {}): LoanResponse {
  const active = status === 'ACTIVE' || status === 'PAID_OFF' || status === 'REQUIRES_ATTENTION';
  const installments = Array.from({ length: 6 }, (_, i) =>
    installment(i + 1, active ? (i < 2 ? 'PAID' : 'SCHEDULED') : 'SCHEDULED', active ? {} : { dueAt: null })
  );
  return {
    id: 'loan-1',
    accountNumber: '0000000001',
    currency: 'ARS',
    amount: '10000.00',
    termMonths: 6,
    annualRate: '60.00',
    installmentAmount: '1850.50',
    totalInterest: '1103.00',
    totalAmount: '11103.00',
    status,
    failureReason: null,
    createdAt: '2026-12-14T10:00:00Z',
    disbursedAt: active ? '2026-12-14T10:00:05Z' : null,
    paidOffAt: status === 'PAID_OFF' ? '2027-06-14T10:00:05Z' : null,
    updatedAt: '2026-12-14T10:00:05Z',
    paidInstallments: 2,
    outstandingPrincipal: '6666.67',
    nextInstallment: installments[2],
    installments,
    ...overrides
  };
}

export function problem(status: number, errorCode: string, errors?: { field: string; message: string }[]): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: { errorCode, status, title: '', type: '', detail: '', errors } });
}
