import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { environment } from '../../../../environments/environment';
import { TransferResponse } from '../../../core/api/models';
import { TRANSFER_POLL_INTERVAL_MS, TransfersService } from './transfers.service';

describe('TransfersService', () => {
  let service: TransfersService;
  let httpMock: HttpTestingController;

  const baseTransfer: Omit<TransferResponse, 'status'> = {
    id: 'transfer-1',
    sourceAccountNumber: '0000000001',
    destinationAccountNumber: '0000000002',
    amount: '100.00',
    currency: 'ARS',
    description: null,
    failureReason: null,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z'
  };

  function transferWith(status: TransferResponse['status']): TransferResponse {
    return { ...baseTransfer, status };
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HttpClientTestingModule] });
    service = TestBed.inject(TransfersService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  // AC-005-06
  it('create() posts the transfer request and observes the full response (for the Location/202 semantics)', () => {
    service.create({
      sourceAccountNumber: '0000000001',
      destinationAccountNumber: '0000000002',
      amount: '100.00'
    }).subscribe((response) => {
      expect(response.status).toBe(202);
      expect(response.body).toEqual({ id: 'transfer-1', status: 'PENDING' });
    });

    const req = httpMock.expectOne(`${environment.apiUrl}/transfers`);
    expect(req.request.method).toBe('POST');
    req.flush({ id: 'transfer-1', status: 'PENDING' }, { status: 202, statusText: 'Accepted' });
  });

  // AC-005-06
  it('encodes the transfer id in the path', () => {
    service.get('a/b ?').subscribe();

    httpMock.expectOne(`${environment.apiUrl}/transfers/a%2Fb%20%3F`).flush({});
  });

  // AC-005-06
  it('get() calls GET /transfers/{id}', () => {
    service.get('transfer-1').subscribe((transfer) => expect(transfer.id).toBe('transfer-1'));

    const req = httpMock.expectOne(`${environment.apiUrl}/transfers/transfer-1`);
    expect(req.request.method).toBe('GET');
    req.flush(transferWith('PENDING'));
  });

  // AC-005-06
  it('list() calls GET /transfers with page/size params', () => {
    service.list(0, 20).subscribe();

    const req = httpMock.expectOne((request) => request.url === `${environment.apiUrl}/transfers`);
    expect(req.request.params.get('page')).toBe('0');
    expect(req.request.params.get('size')).toBe('20');
    req.flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
  });

  // AC-005-04
  it('pollUntilFinal() polls every second and stops as soon as a final state is reached', fakeAsync(() => {
    const emitted: TransferResponse[] = [];

    service.pollUntilFinal('transfer-1').subscribe((transfer) => emitted.push(transfer));

    // First call happens immediately.
    httpMock.expectOne(`${environment.apiUrl}/transfers/transfer-1`).flush(transferWith('PENDING'));
    expect(emitted.length).toBe(1);

    tick(TRANSFER_POLL_INTERVAL_MS);
    httpMock.expectOne(`${environment.apiUrl}/transfers/transfer-1`).flush(transferWith('DEBITED'));
    expect(emitted.length).toBe(2);

    tick(TRANSFER_POLL_INTERVAL_MS);
    httpMock.expectOne(`${environment.apiUrl}/transfers/transfer-1`).flush(transferWith('COMPLETED'));
    expect(emitted.length).toBe(3);
    expect(emitted[2].status).toBe('COMPLETED');

    // No further requests after reaching a final state.
    tick(TRANSFER_POLL_INTERVAL_MS * 3);
    httpMock.expectNone(`${environment.apiUrl}/transfers/transfer-1`);
  }));

  // AC-005-04
  it('pollUntilFinal() stops after the max duration even if the transfer never reaches a final state', fakeAsync(() => {
    const emitted: TransferResponse[] = [];
    let completed = false;

    service.pollUntilFinal('transfer-1', 1000, 3000).subscribe({
      next: (transfer) => emitted.push(transfer),
      complete: () => (completed = true)
    });

    // t=0: first call, immediate.
    httpMock.expectOne(`${environment.apiUrl}/transfers/transfer-1`).flush(transferWith('PENDING'));
    // t=1000: deadline (t=3000) not yet reached -> schedules another poll.
    tick(1000);
    httpMock.expectOne(`${environment.apiUrl}/transfers/transfer-1`).flush(transferWith('PENDING'));
    // t=2000: still before the deadline -> schedules another poll, which will fire exactly at t=3000.
    tick(1000);
    httpMock.expectOne(`${environment.apiUrl}/transfers/transfer-1`).flush(transferWith('PENDING'));
    // t=3000: this poll was already scheduled before the deadline check; its result still arrives,
    // but since Date.now() >= deadline when deciding what to do next, it is the last poll.
    tick(1000);
    httpMock.expectOne(`${environment.apiUrl}/transfers/transfer-1`).flush(transferWith('PENDING'));

    // No further requests: the deadline was reached, expand stops recursing.
    tick(1000);
    httpMock.expectNone(`${environment.apiUrl}/transfers/transfer-1`);

    expect(emitted.length).toBe(4);
    expect(completed).toBe(true);
  }));
});
