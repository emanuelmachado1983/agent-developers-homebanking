import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { environment } from '../../../../environments/environment';
import { CardPaymentStatus } from '../../../core/api/models';
import { SessionService } from '../../../core/auth/session.service';
import { card, cardPayment, pageOf } from '../../../../testing/card-fixtures';
import { CARD_PAYMENT_POLL_INTERVAL_MS, CardsService, NoCardError } from './cards.service';

describe('CardsService', () => {
  let service: CardsService;
  let session: SessionService;
  let httpMock: HttpTestingController;
  const base = `${environment.apiUrl}/cards`;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HttpClientTestingModule] });
    service = TestBed.inject(CardsService);
    session = TestBed.inject(SessionService);
    session.setSession('token-a');
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
    session.clear();
  });

  function loadCard(): void {
    service.loadCard().subscribe();
    httpMock.expectOne(base).flush({ items: [card()] });
  }

  it('loadCard() calls GET /cards and returns the first item, or null', () => {
    let result: unknown = 'unset';
    service.loadCard().subscribe((c) => (result = c));
    const req = httpMock.expectOne(base);
    expect(req.request.method).toBe('GET');
    req.flush({ items: [] });
    expect(result).toBeNull();

    service.loadCard().subscribe((c) => (result = c));
    httpMock.expectOne(base).flush({ items: [card()] });
    expect((result as { id: string }).id).toBe('card-1');
  });

  // AC-017-02
  it('requestCard() calls POST /cards with an empty body', () => {
    let last4 = '';
    service.requestCard().subscribe((c) => (last4 = c.last4));
    const req = httpMock.expectOne(base);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toBeNull();
    req.flush(card(), { status: 201, statusText: 'Created' });
    expect(last4).toBe('1234');
  });

  it('merchants() calls GET /cards/merchants and unwraps the list', () => {
    let names: string[] = [];
    service.merchants().subscribe((m) => (names = m.map((x) => x.name)));
    const req = httpMock.expectOne(`${base}/merchants`);
    expect(req.request.method).toBe('GET');
    req.flush({ merchants: [{ id: 'a', name: 'A', category: 'FUEL' }] });
    expect(names).toEqual(['A']);
  });

  it('reads the cardId once and caches it for the session', () => {
    loadCard();

    service.purchases(0).subscribe();
    const req = httpMock.expectOne((r) => r.url === `${base}/card-1/purchases`);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('page')).toBe('0');
    expect(req.request.params.get('size')).toBe('20');
    req.flush(pageOf([]));

    service.statements(1, 50).subscribe();
    const statements = httpMock.expectOne((r) => r.url === `${base}/card-1/statements`);
    expect(statements.request.params.get('page')).toBe('1');
    expect(statements.request.params.get('size')).toBe('50');
    statements.flush(pageOf([]));
  });

  // AC-017 (cardId cache cleared on logout)
  it('drops the cached cardId when the session changes (logout, another login)', () => {
    loadCard();
    expect(service.knownStatus()).toBe('ACTIVE');

    session.clear();
    session.setSession('token-b');
    expect(service.knownStatus()).toBeUndefined();

    service.purchases(0).subscribe();
    // The cardId is read again from GET /cards, not taken from the previous session.
    httpMock.expectOne(base).flush({ items: [card({ id: 'card-9' })] });
    httpMock.expectOne((r) => r.url === `${base}/card-9/purchases`).flush(pageOf([]));
  });

  it('errors with NoCardError when the user has no card', () => {
    let error: unknown;
    service.statements(0).subscribe({ error: (e) => (error = e) });
    httpMock.expectOne(base).flush({ items: [] });
    expect(error instanceof NoCardError).toBeTrue();
  });

  // AC-017-04
  it('createPurchase() calls POST /cards/{id}/purchases with the body as is and returns the full response', () => {
    loadCard();
    let status = 0;
    service.createPurchase({ merchantId: 'urban-market', amount: '1500.00', installments: 3 }).subscribe((r) => (status = r.status));
    const req = httpMock.expectOne(`${base}/card-1/purchases`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ merchantId: 'urban-market', amount: '1500.00', installments: 3 });
    req.flush({}, { status: 201, statusText: 'Created' });
    expect(status).toBe(201);
  });

  it('statement() calls GET /cards/{id}/statements/{number}', () => {
    loadCard();
    service.statement(2).subscribe();
    const req = httpMock.expectOne(`${base}/card-1/statements/2`);
    expect(req.request.method).toBe('GET');
    req.flush({});
  });

  // AC-017-08
  it('createPayment() calls POST /cards/{id}/payments and returns the full response', () => {
    loadCard();
    let status = 0;
    service.createPayment({ accountNumber: '0000000001', amount: '2300.00' }).subscribe((r) => (status = r.status));
    const req = httpMock.expectOne(`${base}/card-1/payments`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ accountNumber: '0000000001', amount: '2300.00' });
    req.flush({ id: 'cp-1', status: 'PENDING' }, { status: 202, statusText: 'Accepted' });
    expect(status).toBe(202);
  });

  it('payments() and payment() call GET /cards/{id}/payments[/{paymentId}]', () => {
    loadCard();
    service.payments(0, 1).subscribe();
    const list = httpMock.expectOne((r) => r.url === `${base}/card-1/payments`);
    expect(list.request.params.get('size')).toBe('1');
    list.flush(pageOf([]));

    service.payment('cp 1').subscribe();
    const one = httpMock.expectOne(`${base}/card-1/payments/cp%201`);
    expect(one.request.method).toBe('GET');
    one.flush(cardPayment('PENDING'));
  });

  describe('pollWhileInProgress', () => {
    const url = () => `${base}/card-1/payments/cp-1`;

    // AC-017-08
    it('keeps polling while PENDING and stops at COMPLETED', fakeAsync(() => {
      loadCard();
      const emitted: CardPaymentStatus[] = [];
      let completed = false;
      service.pollWhileInProgress('cp-1').subscribe({ next: (p) => emitted.push(p.status), complete: () => (completed = true) });

      httpMock.expectOne(url()).flush(cardPayment('PENDING'));
      tick(CARD_PAYMENT_POLL_INTERVAL_MS);
      httpMock.expectOne(url()).flush(cardPayment('PENDING'));
      tick(CARD_PAYMENT_POLL_INTERVAL_MS);
      httpMock.expectOne(url()).flush(cardPayment('COMPLETED'));

      expect(emitted).toEqual(['PENDING', 'PENDING', 'COMPLETED']);
      expect(completed).toBeTrue();
      tick(CARD_PAYMENT_POLL_INTERVAL_MS * 3);
      httpMock.expectNone(url());
    }));

    it('does not poll a payment that is already in a final status', fakeAsync(() => {
      loadCard();
      for (const status of ['COMPLETED', 'FAILED', 'REQUIRES_ATTENTION'] as const) {
        let completed = false;
        service.pollWhileInProgress('cp-1').subscribe({ complete: () => (completed = true) });
        httpMock.expectOne(url()).flush(cardPayment(status));
        expect(completed).withContext(status).toBeTrue();
        tick(CARD_PAYMENT_POLL_INTERVAL_MS * 2);
        httpMock.expectNone(url());
      }
    }));

    it('stops after maxMs while the payment is still PENDING', fakeAsync(() => {
      loadCard();
      let completed = false;
      let polls = 0;
      service.pollWhileInProgress('cp-1', 1000, 3000).subscribe({ next: () => polls++, complete: () => (completed = true) });

      for (let i = 0; i < 10 && !completed; i++) {
        httpMock.match(url()).forEach((req) => req.flush(cardPayment('PENDING')));
        tick(1000);
      }
      expect(completed).toBeTrue();
      expect(polls).toBeLessThanOrEqual(5);
      expect(polls).toBeGreaterThanOrEqual(3);
      httpMock.expectNone(url());
    }));

    it('emits an HTTP error to the subscriber and stops', fakeAsync(() => {
      loadCard();
      let failed = false;
      service.pollWhileInProgress('cp-1').subscribe({ error: () => (failed = true) });
      httpMock.expectOne(url()).flush({ errorCode: 'CARD_PAYMENT_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
      expect(failed).toBeTrue();
      tick(CARD_PAYMENT_POLL_INTERVAL_MS * 2);
      httpMock.expectNone(url());
    }));
  });
});
