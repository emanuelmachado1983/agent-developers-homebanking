import { HttpClient, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { EMPTY, Observable, expand, map, switchMap, timer } from 'rxjs';
import { environment } from '../../../../environments/environment';
import {
  Biller,
  BillersResponse,
  CreatePaymentRequest,
  CreatePaymentResponse,
  PAYMENT_IN_PROGRESS_STATES,
  Page,
  PaymentResponse
} from '../../../core/api/models';

export const PAYMENT_POLL_INTERVAL_MS = 1000;
export const PAYMENT_POLL_MAX_MS = 30000;

function isInProgress(payment: PaymentResponse): boolean {
  return (PAYMENT_IN_PROGRESS_STATES as readonly string[]).includes(payment.status);
}

@Injectable({ providedIn: 'root' })
export class PaymentsService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${environment.apiUrl}/payments`;

  /** The biller catalog of the bank, ordered by name by the API. */
  billers(): Observable<Biller[]> {
    return this.http.get<BillersResponse>(`${this.baseUrl}/billers`).pipe(map((response) => response.billers));
  }

  create(request: CreatePaymentRequest): Observable<HttpResponse<CreatePaymentResponse>> {
    return this.http.post<CreatePaymentResponse>(this.baseUrl, request, { observe: 'response' });
  }

  get(id: string): Observable<PaymentResponse> {
    return this.http.get<PaymentResponse>(`${this.baseUrl}/${encodeURIComponent(id)}`);
  }

  list(page: number, size = 20): Observable<Page<PaymentResponse>> {
    return this.http.get<Page<PaymentResponse>>(this.baseUrl, { params: { page, size } });
  }

  /**
   * Polls `GET /api/payments/{id}` every `intervalMs` while the payment is PENDING, for at most `maxMs` since the first
   * call. Emits one value per poll, including the first (immediate) one. Any other status ends it.
   */
  pollWhileInProgress(
    id: string,
    intervalMs: number = PAYMENT_POLL_INTERVAL_MS,
    maxMs: number = PAYMENT_POLL_MAX_MS
  ): Observable<PaymentResponse> {
    const deadline = Date.now() + maxMs;

    return this.get(id).pipe(
      expand((payment) => {
        if (!isInProgress(payment) || Date.now() >= deadline) {
          return EMPTY;
        }
        return timer(intervalMs).pipe(switchMap(() => this.get(id)));
      })
    );
  }
}
