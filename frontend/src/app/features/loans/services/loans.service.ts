import { HttpClient, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { EMPTY, Observable, expand, switchMap, timer } from 'rxjs';
import { environment } from '../../../../environments/environment';
import {
  CreateLoanRequest,
  CreateLoanResponse,
  LoanOfferResponse,
  LoanQuoteResponse,
  LoanResponse,
  Page
} from '../../../core/api/models';

export const LOAN_POLL_INTERVAL_MS = 1000;
export const LOAN_POLL_MAX_MS = 30000;

/** A loan changes on its own within seconds while its disbursement is pending or an installment is being collected. */
export function isLoanInProgress(loan: LoanResponse): boolean {
  return loan.status === 'PENDING' || loan.nextInstallment?.status === 'COLLECTING';
}

@Injectable({ providedIn: 'root' })
export class LoansService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${environment.apiUrl}/loans`;

  offer(): Observable<LoanOfferResponse> {
    return this.http.get<LoanOfferResponse>(`${this.baseUrl}/offer`);
  }

  /** A simulation: the amount goes as the string normalized to `1234.50`. Stores nothing. */
  quote(amount: string, termMonths: number): Observable<LoanQuoteResponse> {
    return this.http.get<LoanQuoteResponse>(`${this.baseUrl}/quote`, { params: { amount, termMonths } });
  }

  create(request: CreateLoanRequest): Observable<HttpResponse<CreateLoanResponse>> {
    return this.http.post<CreateLoanResponse>(this.baseUrl, request, { observe: 'response' });
  }

  get(id: string): Observable<LoanResponse> {
    return this.http.get<LoanResponse>(`${this.baseUrl}/${encodeURIComponent(id)}`);
  }

  list(page: number, size = 20): Observable<Page<LoanResponse>> {
    return this.http.get<Page<LoanResponse>>(this.baseUrl, { params: { page, size } });
  }

  /**
   * Polls `GET /api/loans/{id}` every `intervalMs` while the loan is PENDING or its next installment is COLLECTING, for
   * at most `maxMs` since the first call. Emits one value per poll, including the first (immediate) one.
   */
  pollWhileInProgress(
    id: string,
    intervalMs: number = LOAN_POLL_INTERVAL_MS,
    maxMs: number = LOAN_POLL_MAX_MS
  ): Observable<LoanResponse> {
    const deadline = Date.now() + maxMs;

    return this.get(id).pipe(
      expand((loan) => {
        if (!isLoanInProgress(loan) || Date.now() >= deadline) {
          return EMPTY;
        }
        return timer(intervalMs).pipe(switchMap(() => this.get(id)));
      })
    );
  }
}
