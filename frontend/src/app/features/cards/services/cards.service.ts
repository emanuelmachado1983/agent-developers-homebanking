import { HttpClient, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { EMPTY, Observable, expand, map, of, switchMap, tap, throwError, timer } from 'rxjs';
import { environment } from '../../../../environments/environment';
import {
  CARD_PAYMENT_IN_PROGRESS_STATES,
  CardPaymentResponse,
  CardResponse,
  CardStatus,
  CardsListResponse,
  CreateCardPaymentRequest,
  CreateCardPaymentResponse,
  CreatePurchaseRequest,
  Merchant,
  MerchantsResponse,
  Page,
  PurchaseListItem,
  PurchaseResponse,
  StatementResponse
} from '../../../core/api/models';
import { SessionService } from '../../../core/auth/session.service';

export const CARD_PAYMENT_POLL_INTERVAL_MS = 1000;
export const CARD_PAYMENT_POLL_MAX_MS = 30000;

/** The user has no card: pages other than the request page send the user to `/cards`. */
export class NoCardError extends Error {
  constructor() {
    super('The user has no card');
    this.name = 'NoCardError';
  }
}

function isInProgress(payment: CardPaymentResponse): boolean {
  return (CARD_PAYMENT_IN_PROGRESS_STATES as readonly string[]).includes(payment.status);
}

@Injectable({ providedIn: 'root' })
export class CardsService {
  private readonly http = inject(HttpClient);
  private readonly session = inject(SessionService);
  private readonly baseUrl = `${environment.apiUrl}/cards`;

  /** `cardId` cached for the session: it is dropped when the token changes (logout, another login). */
  private cached: { token: string | null; cardId: string; status: CardStatus } | null = null;

  /** Status of the card as of the last time it was read in this session (undefined when never read). */
  knownStatus(): CardStatus | undefined {
    const cached = this.cached;
    return cached && cached.token === this.session.token() ? cached.status : undefined;
  }

  /** The caller's card (`GET /api/cards`), or `null` when there is none. Remembers the `cardId`. */
  loadCard(): Observable<CardResponse | null> {
    return this.http.get<CardsListResponse>(this.baseUrl).pipe(
      map((response) => response.items[0] ?? null),
      tap((card) => this.remember(card))
    );
  }

  /** The `cardId` of the caller: cached, read from the API the first time. Errors with `NoCardError` without a card. */
  cardId(): Observable<string> {
    const cached = this.cached;
    if (cached && cached.token === this.session.token()) {
      return of(cached.cardId);
    }
    return this.loadCard().pipe(
      switchMap((card) => (card ? of(card.id) : throwError(() => new NoCardError())))
    );
  }

  requestCard(): Observable<CardResponse> {
    return this.http.post<CardResponse>(this.baseUrl, null).pipe(tap((card) => this.remember(card)));
  }

  merchants(): Observable<Merchant[]> {
    return this.http.get<MerchantsResponse>(`${this.baseUrl}/merchants`).pipe(map((response) => response.merchants));
  }

  purchases(page: number, size = 20): Observable<Page<PurchaseListItem>> {
    return this.cardId().pipe(
      switchMap((id) => this.http.get<Page<PurchaseListItem>>(`${this.cardUrl(id)}/purchases`, { params: { page, size } }))
    );
  }

  createPurchase(request: CreatePurchaseRequest): Observable<HttpResponse<PurchaseResponse>> {
    return this.cardId().pipe(
      switchMap((id) => this.http.post<PurchaseResponse>(`${this.cardUrl(id)}/purchases`, request, { observe: 'response' }))
    );
  }

  statements(page: number, size = 20): Observable<Page<StatementResponse>> {
    return this.cardId().pipe(
      switchMap((id) => this.http.get<Page<StatementResponse>>(`${this.cardUrl(id)}/statements`, { params: { page, size } }))
    );
  }

  statement(number: number | string): Observable<StatementResponse> {
    return this.cardId().pipe(
      switchMap((id) => this.http.get<StatementResponse>(`${this.cardUrl(id)}/statements/${encodeURIComponent(String(number))}`))
    );
  }

  createPayment(request: CreateCardPaymentRequest): Observable<HttpResponse<CreateCardPaymentResponse>> {
    return this.cardId().pipe(
      switchMap((id) =>
        this.http.post<CreateCardPaymentResponse>(`${this.cardUrl(id)}/payments`, request, { observe: 'response' })
      )
    );
  }

  payments(page: number, size = 20): Observable<Page<CardPaymentResponse>> {
    return this.cardId().pipe(
      switchMap((id) => this.http.get<Page<CardPaymentResponse>>(`${this.cardUrl(id)}/payments`, { params: { page, size } }))
    );
  }

  payment(paymentId: string): Observable<CardPaymentResponse> {
    return this.cardId().pipe(
      switchMap((id) => this.http.get<CardPaymentResponse>(`${this.cardUrl(id)}/payments/${encodeURIComponent(paymentId)}`))
    );
  }

  /**
   * Polls the payment every `intervalMs` while it is PENDING, for at most `maxMs` since the first call. Emits one value
   * per poll, including the first (immediate) one. Any other status ends it.
   */
  pollWhileInProgress(
    paymentId: string,
    intervalMs: number = CARD_PAYMENT_POLL_INTERVAL_MS,
    maxMs: number = CARD_PAYMENT_POLL_MAX_MS
  ): Observable<CardPaymentResponse> {
    const deadline = Date.now() + maxMs;

    return this.payment(paymentId).pipe(
      expand((payment) => {
        if (!isInProgress(payment) || Date.now() >= deadline) {
          return EMPTY;
        }
        return timer(intervalMs).pipe(switchMap(() => this.payment(paymentId)));
      })
    );
  }

  private cardUrl(cardId: string): string {
    return `${this.baseUrl}/${encodeURIComponent(cardId)}`;
  }

  private remember(card: CardResponse | null): void {
    this.cached = card ? { token: this.session.token(), cardId: card.id, status: card.status } : null;
  }
}
