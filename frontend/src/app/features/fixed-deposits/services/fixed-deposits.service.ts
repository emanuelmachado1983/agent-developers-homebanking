import { HttpClient, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { EMPTY, Observable, expand, switchMap, timer } from 'rxjs';
import { environment } from '../../../../environments/environment';
import {
  CreateFixedDepositRequest,
  CreateFixedDepositResponse,
  Currency,
  FIXED_DEPOSIT_IN_PROGRESS_STATES,
  FixedDepositQuoteResponse,
  FixedDepositRatesResponse,
  FixedDepositResponse,
  Page
} from '../../../core/api/models';

export const FIXED_DEPOSIT_POLL_INTERVAL_MS = 1000;
export const FIXED_DEPOSIT_POLL_MAX_MS = 30000;

function isInProgress(deposit: FixedDepositResponse): boolean {
  return (FIXED_DEPOSIT_IN_PROGRESS_STATES as readonly string[]).includes(deposit.status);
}

@Injectable({ providedIn: 'root' })
export class FixedDepositsService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${environment.apiUrl}/fixed-deposits`;

  rates(): Observable<FixedDepositRatesResponse> {
    return this.http.get<FixedDepositRatesResponse>(`${this.baseUrl}/rates`);
  }

  /** A simulation: the amount goes as the string the user typed, normalized to `1234.50`. Stores nothing. */
  quote(currency: Currency, amount: string, termDays: number): Observable<FixedDepositQuoteResponse> {
    return this.http.get<FixedDepositQuoteResponse>(`${this.baseUrl}/quote`, {
      params: { currency, amount, termDays }
    });
  }

  create(request: CreateFixedDepositRequest): Observable<HttpResponse<CreateFixedDepositResponse>> {
    return this.http.post<CreateFixedDepositResponse>(this.baseUrl, request, { observe: 'response' });
  }

  get(id: string): Observable<FixedDepositResponse> {
    return this.http.get<FixedDepositResponse>(`${this.baseUrl}/${encodeURIComponent(id)}`);
  }

  list(page: number, size = 20): Observable<Page<FixedDepositResponse>> {
    return this.http.get<Page<FixedDepositResponse>>(this.baseUrl, { params: { page, size } });
  }

  /**
   * Polls `GET /api/fixed-deposits/{id}` every `intervalMs` while the deposit is PENDING or MATURING, for at most
   * `maxMs` since the first call. Emits one value per poll, including the first (immediate) one. ACTIVE, PAID, FAILED
   * and REQUIRES_ATTENTION end it: ACTIVE can last days and is not polled.
   */
  pollWhileInProgress(
    id: string,
    intervalMs: number = FIXED_DEPOSIT_POLL_INTERVAL_MS,
    maxMs: number = FIXED_DEPOSIT_POLL_MAX_MS
  ): Observable<FixedDepositResponse> {
    const deadline = Date.now() + maxMs;

    return this.get(id).pipe(
      expand((deposit) => {
        if (!isInProgress(deposit) || Date.now() >= deadline) {
          return EMPTY;
        }
        return timer(intervalMs).pipe(switchMap(() => this.get(id)));
      })
    );
  }
}
