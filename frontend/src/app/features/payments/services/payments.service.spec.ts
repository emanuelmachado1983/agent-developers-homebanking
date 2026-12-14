import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { environment } from '../../../../environments/environment';
import { PaymentResponse, PaymentStatus } from '../../../core/api/models';
import { PAYMENT_POLL_INTERVAL_MS, PaymentsService } from './payments.service';

describe('PaymentsService', () => {
  let service: PaymentsService;
  let httpMock: HttpTestingController;
  const base = `${environment.apiUrl}/payments`;

  function payment(status: PaymentStatus): PaymentResponse {
    return {
      id: 'p-1',
      accountNumber: '0000000001',
      currency: 'ARS',
      billerId: 'northern-electric',
      billerName: 'Northern Electric',
      customerReference: '00123456',
      amount: '15000.00',
      status,
      failureReason: null,
      createdAt: '2026-12-14T10:00:00Z',
      completedAt: null,
      updatedAt: '2026-12-14T10:00:00Z'
    };
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HttpClientTestingModule] });
    service = TestBed.inject(PaymentsService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('billers() calls GET /payments/billers and unwraps the list', () => {
    let result: string[] = [];
    service.billers().subscribe((billers) => (result = billers.map((b) => b.id)));

    const req = httpMock.expectOne(`${base}/billers`);
    expect(req.request.method).toBe('GET');
    req.flush({
      billers: [{ id: 'atlas-insurance', name: 'Atlas Insurance', category: 'INSURANCE', currency: 'USD', referencePattern: 'POL-\\d{7}' }]
    });
    expect(result).toEqual(['atlas-insurance']);
  });

  // AC-013-04
  it('create() calls POST /payments with the body as is (amount as a string) and returns the full response', () => {
    let status = 0;
    service
      .create({ accountNumber: '0000000001', billerId: 'northern-electric', customerReference: '00123456', amount: '15000.00' })
      .subscribe((response) => (status = response.status));

    const req = httpMock.expectOne(base);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      accountNumber: '0000000001',
      billerId: 'northern-electric',
      customerReference: '00123456',
      amount: '15000.00'
    });
    req.flush({ id: 'p-1', status: 'PENDING' }, { status: 202, statusText: 'Accepted' });
    expect(status).toBe(202);
  });

  it('get() calls GET /payments/{id}', () => {
    service.get('p-1').subscribe((p) => expect(p.billerName).toBe('Northern Electric'));

    const req = httpMock.expectOne(`${base}/p-1`);
    expect(req.request.method).toBe('GET');
    req.flush(payment('COMPLETED'));
  });

  it('list() calls GET /payments with page and size (20 by default)', () => {
    service.list(2).subscribe();
    let req = httpMock.expectOne((r) => r.url === base);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('page')).toBe('2');
    expect(req.request.params.get('size')).toBe('20');
    req.flush({ content: [], page: 2, size: 20, totalElements: 0, totalPages: 0 });

    service.list(0, 50).subscribe();
    req = httpMock.expectOne((r) => r.url === base);
    expect(req.request.params.get('size')).toBe('50');
    req.flush({ content: [], page: 0, size: 50, totalElements: 0, totalPages: 0 });
  });

  describe('pollWhileInProgress', () => {
    // AC-013-05
    it('keeps polling while PENDING and stops at COMPLETED', fakeAsync(() => {
      const emitted: PaymentStatus[] = [];
      let completed = false;
      service.pollWhileInProgress('p-1').subscribe({ next: (p) => emitted.push(p.status), complete: () => (completed = true) });

      httpMock.expectOne(`${base}/p-1`).flush(payment('PENDING'));
      expect(completed).toBeFalse();
      tick(PAYMENT_POLL_INTERVAL_MS);
      httpMock.expectOne(`${base}/p-1`).flush(payment('PENDING'));
      tick(PAYMENT_POLL_INTERVAL_MS);
      httpMock.expectOne(`${base}/p-1`).flush(payment('COMPLETED'));

      expect(emitted).toEqual(['PENDING', 'PENDING', 'COMPLETED']);
      expect(completed).toBeTrue();
      tick(PAYMENT_POLL_INTERVAL_MS * 3);
      httpMock.expectNone(`${base}/p-1`);
    }));

    // AC-013-05
    it('does not poll a payment that is already in a final status', fakeAsync(() => {
      for (const status of ['COMPLETED', 'FAILED', 'REQUIRES_ATTENTION'] as const) {
        let completed = false;
        service.pollWhileInProgress('p-1').subscribe({ complete: () => (completed = true) });
        httpMock.expectOne(`${base}/p-1`).flush(payment(status));
        expect(completed).withContext(status).toBeTrue();
        tick(PAYMENT_POLL_INTERVAL_MS * 2);
        httpMock.expectNone(`${base}/p-1`);
      }
    }));

    // AC-013-05
    it('stops after maxMs while the payment is still PENDING', fakeAsync(() => {
      let completed = false;
      let polls = 0;
      service.pollWhileInProgress('p-1', 1000, 3000).subscribe({ next: () => polls++, complete: () => (completed = true) });

      for (let i = 0; i < 10 && !completed; i++) {
        httpMock.match(`${base}/p-1`).forEach((req) => req.flush(payment('PENDING')));
        tick(1000);
      }

      expect(completed).toBeTrue();
      expect(polls).toBeGreaterThanOrEqual(3);
      expect(polls).toBeLessThanOrEqual(5);
    }));
  });
});
