import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { environment } from '../../../../environments/environment';
import { FixedDepositResponse, FixedDepositStatus } from '../../../core/api/models';
import { FIXED_DEPOSIT_POLL_INTERVAL_MS, FixedDepositsService } from './fixed-deposits.service';

describe('FixedDepositsService', () => {
  let service: FixedDepositsService;
  let httpMock: HttpTestingController;
  const base = `${environment.apiUrl}/fixed-deposits`;

  function deposit(status: FixedDepositStatus): FixedDepositResponse {
    return {
      id: 'fd-1',
      accountNumber: '0000000001',
      currency: 'ARS',
      amount: '100000.00',
      termDays: 30,
      annualRate: '29.00',
      interest: '2383.56',
      payoutAmount: '102383.56',
      status,
      failureReason: null,
      createdAt: '2026-12-13T10:00:00Z',
      constitutedAt: null,
      maturesAt: null,
      paidAt: null,
      updatedAt: '2026-12-13T10:00:00Z'
    };
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HttpClientTestingModule] });
    service = TestBed.inject(FixedDepositsService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  // AC-011-02
  it('rates() calls GET /fixed-deposits/rates', () => {
    service.rates().subscribe((rates) => expect(rates.terms).toEqual([30]));

    const req = httpMock.expectOne(`${base}/rates`);
    expect(req.request.method).toBe('GET');
    req.flush({ terms: [30], rates: [], limits: [] });
  });

  // AC-011-03
  it('quote() calls GET /fixed-deposits/quote with currency, amount (string) and termDays', () => {
    service.quote('ARS', '100000.00', 30).subscribe((quote) => expect(quote.payoutAmount).toBe('102383.56'));

    const req = httpMock.expectOne((r) => r.url === `${base}/quote`);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('currency')).toBe('ARS');
    expect(req.request.params.get('amount')).toBe('100000.00');
    expect(req.request.params.get('termDays')).toBe('30');
    req.flush({
      currency: 'ARS',
      amount: '100000.00',
      termDays: 30,
      annualRate: '29.00',
      interest: '2383.56',
      payoutAmount: '102383.56',
      estimatedMaturesAt: '2027-01-12T14:03:22Z'
    });
  });

  // AC-011-04
  it('create() posts the request and observes the full response (202 + id)', () => {
    service.create({ accountNumber: '0000000001', amount: '100000.00', termDays: 30 }).subscribe((response) => {
      expect(response.status).toBe(202);
      expect(response.body).toEqual({ id: 'fd-1', status: 'PENDING' });
    });

    const req = httpMock.expectOne(base);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ accountNumber: '0000000001', amount: '100000.00', termDays: 30 });
    req.flush({ id: 'fd-1', status: 'PENDING' }, { status: 202, statusText: 'Accepted' });
  });

  it('get() calls GET /fixed-deposits/{id} and encodes the id', () => {
    service.get('a/b ?').subscribe();

    const req = httpMock.expectOne(`${base}/a%2Fb%20%3F`);
    expect(req.request.method).toBe('GET');
    req.flush(deposit('ACTIVE'));
  });

  it('list() calls GET /fixed-deposits with page and size (default size 20)', () => {
    service.list(2).subscribe();

    const req = httpMock.expectOne((r) => r.url === base);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('page')).toBe('2');
    expect(req.request.params.get('size')).toBe('20');
    req.flush({ content: [], page: 2, size: 20, totalElements: 0, totalPages: 0 });
  });

  describe('pollWhileInProgress', () => {
    // AC-011-05
    it('keeps polling while PENDING and stops at ACTIVE', fakeAsync(() => {
      const emitted: FixedDepositStatus[] = [];
      let completed = false;
      service.pollWhileInProgress('fd-1').subscribe({ next: (d) => emitted.push(d.status), complete: () => (completed = true) });

      httpMock.expectOne(`${base}/fd-1`).flush(deposit('PENDING'));
      expect(completed).toBeFalse();
      tick(FIXED_DEPOSIT_POLL_INTERVAL_MS);
      httpMock.expectOne(`${base}/fd-1`).flush(deposit('PENDING'));
      tick(FIXED_DEPOSIT_POLL_INTERVAL_MS);
      httpMock.expectOne(`${base}/fd-1`).flush(deposit('ACTIVE'));

      expect(emitted).toEqual(['PENDING', 'PENDING', 'ACTIVE']);
      expect(completed).toBeTrue();
      tick(FIXED_DEPOSIT_POLL_INTERVAL_MS * 3);
      httpMock.expectNone(`${base}/fd-1`);
    }));

    // AC-011-05
    it('keeps polling while MATURING and stops at PAID', fakeAsync(() => {
      const emitted: FixedDepositStatus[] = [];
      service.pollWhileInProgress('fd-1').subscribe((d) => emitted.push(d.status));

      httpMock.expectOne(`${base}/fd-1`).flush(deposit('MATURING'));
      tick(FIXED_DEPOSIT_POLL_INTERVAL_MS);
      httpMock.expectOne(`${base}/fd-1`).flush(deposit('PAID'));

      expect(emitted).toEqual(['MATURING', 'PAID']);
      tick(FIXED_DEPOSIT_POLL_INTERVAL_MS * 3);
      httpMock.expectNone(`${base}/fd-1`);
    }));

    // AC-011-05
    it('does not poll an ACTIVE deposit (maturity can be days away) nor the other final states', fakeAsync(() => {
      for (const status of ['ACTIVE', 'PAID', 'FAILED', 'REQUIRES_ATTENTION'] as const) {
        let completed = false;
        service.pollWhileInProgress('fd-1').subscribe({ complete: () => (completed = true) });
        httpMock.expectOne(`${base}/fd-1`).flush(deposit(status));
        expect(completed).withContext(status).toBeTrue();
        tick(FIXED_DEPOSIT_POLL_INTERVAL_MS * 2);
        httpMock.expectNone(`${base}/fd-1`);
      }
    }));

    // AC-011-05
    it('stops after maxMs while the deposit is still in progress', fakeAsync(() => {
      let completed = false;
      let polls = 0;
      service.pollWhileInProgress('fd-1', 1000, 3000).subscribe({ next: () => polls++, complete: () => (completed = true) });

      for (let i = 0; i < 10 && !completed; i++) {
        const pending = httpMock.match(`${base}/fd-1`);
        pending.forEach((req) => req.flush(deposit('PENDING')));
        tick(1000);
      }

      expect(completed).toBeTrue();
      expect(polls).toBeGreaterThanOrEqual(3);
      expect(polls).toBeLessThanOrEqual(5);
    }));
  });
});
