import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { environment } from '../../../../environments/environment';
import { LoanResponse } from '../../../core/api/models';
import { OFFER, installment, loan, quoteFor } from '../../../../testing/loan-fixtures';
import { LOAN_POLL_INTERVAL_MS, LOAN_POLL_MAX_MS, LoansService } from './loans.service';

describe('LoansService', () => {
  let service: LoansService;
  let httpMock: HttpTestingController;
  const base = `${environment.apiUrl}/loans`;

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HttpClientTestingModule] });
    service = TestBed.inject(LoansService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('offer() calls GET /loans/offer', () => {
    let terms: number[] = [];
    service.offer().subscribe((offer) => (terms = offer.terms));

    const req = httpMock.expectOne(`${base}/offer`);
    expect(req.request.method).toBe('GET');
    req.flush(OFFER);
    expect(terms).toEqual([6, 12, 18, 24, 36]);
  });

  // AC-015-02
  it('quote() calls GET /loans/quote with amount (string) and termMonths', () => {
    service.quote('100000.00', 12).subscribe();

    const req = httpMock.expectOne((r) => r.url === `${base}/quote`);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('amount')).toBe('100000.00');
    expect(req.request.params.get('termMonths')).toBe('12');
    req.flush(quoteFor('100000.00', 12));
  });

  // AC-015-05
  it('create() calls POST /loans with the body as is and returns the full response', () => {
    let status = 0;
    service.create({ accountNumber: '0000000001', amount: '100000.00', termMonths: 12 }).subscribe((response) => (status = response.status));

    const req = httpMock.expectOne(base);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ accountNumber: '0000000001', amount: '100000.00', termMonths: 12 });
    req.flush({ id: 'l-1', status: 'PENDING' }, { status: 202, statusText: 'Accepted' });
    expect(status).toBe(202);
  });

  it('get() calls GET /loans/{id}', () => {
    service.get('l 1').subscribe();
    const req = httpMock.expectOne(`${base}/l%201`);
    expect(req.request.method).toBe('GET');
    req.flush(loan('ACTIVE'));
  });

  it('list() calls GET /loans with page and size (default 20)', () => {
    service.list(2).subscribe();
    const req = httpMock.expectOne((r) => r.url === base);
    expect(req.request.params.get('page')).toBe('2');
    expect(req.request.params.get('size')).toBe('20');
    req.flush({ content: [], page: 2, size: 20, totalElements: 0, totalPages: 0 });
  });

  describe('pollWhileInProgress', () => {
    function answer(response: LoanResponse): void {
      httpMock.expectOne(`${base}/loan-1`).flush(response);
    }

    // AC-015-06
    it('polls every second while PENDING and stops when the loan is ACTIVE', fakeAsync(() => {
      const seen: string[] = [];
      let completed = false;
      service.pollWhileInProgress('loan-1').subscribe({ next: (l) => seen.push(l.status), complete: () => (completed = true) });

      answer(loan('PENDING'));
      tick(LOAN_POLL_INTERVAL_MS);
      answer(loan('PENDING'));
      tick(LOAN_POLL_INTERVAL_MS);
      answer(loan('ACTIVE', { nextInstallment: installment(1, 'SCHEDULED') }));

      expect(seen).toEqual(['PENDING', 'PENDING', 'ACTIVE']);
      expect(completed).toBeTrue();
      tick(5 * LOAN_POLL_INTERVAL_MS);
      httpMock.expectNone(`${base}/loan-1`);
    }));

    it('keeps polling while the next installment is COLLECTING', fakeAsync(() => {
      const seen: string[] = [];
      service.pollWhileInProgress('loan-1').subscribe((l) => seen.push(l.nextInstallment?.status ?? 'none'));

      answer(loan('ACTIVE', { nextInstallment: installment(3, 'COLLECTING') }));
      tick(LOAN_POLL_INTERVAL_MS);
      answer(loan('ACTIVE', { nextInstallment: installment(4, 'SCHEDULED'), paidInstallments: 3 }));

      expect(seen).toEqual(['COLLECTING', 'SCHEDULED']);
      tick(2 * LOAN_POLL_INTERVAL_MS);
      httpMock.expectNone(`${base}/loan-1`);
    }));

    it('does not poll an ACTIVE loan with nothing in progress', fakeAsync(() => {
      let count = 0;
      service.pollWhileInProgress('loan-1').subscribe(() => count++);
      answer(loan('ACTIVE'));
      tick(3 * LOAN_POLL_INTERVAL_MS);
      httpMock.expectNone(`${base}/loan-1`);
      expect(count).toBe(1);
    }));

    // AC-015-06
    it('stops after 30 s even if the loan is still PENDING', fakeAsync(() => {
      let completed = false;
      let count = 0;
      service.pollWhileInProgress('loan-1').subscribe({ next: () => count++, complete: () => (completed = true) });

      for (let elapsed = 0; elapsed <= LOAN_POLL_MAX_MS + LOAN_POLL_INTERVAL_MS && !completed; elapsed += LOAN_POLL_INTERVAL_MS) {
        answer(loan('PENDING'));
        tick(LOAN_POLL_INTERVAL_MS);
      }

      expect(completed).toBeTrue();
      expect(count).toBeGreaterThanOrEqual(30);
      expect(count).toBeLessThanOrEqual(32);
    }));
  });
});
