import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../../environments/environment';
import { AccountResponse, LedgerEntryResponse, Page } from '../../../core/api/models';
import { AccountsService } from './accounts.service';

describe('AccountsService', () => {
  let service: AccountsService;
  let httpMock: HttpTestingController;

  const account: AccountResponse = {
    accountNumber: '0000000001',
    type: 'CAJA_AHORRO',
    currency: 'ARS',
    balance: '0.00',
    status: 'ACTIVE',
    openedAt: '2026-01-01T00:00:00Z'
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HttpClientTestingModule] });
    service = TestBed.inject(AccountsService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  // AC-005-06
  it('list() calls GET /accounts', () => {
    service.list().subscribe((accounts) => expect(accounts).toEqual([account]));

    const req = httpMock.expectOne(`${environment.apiUrl}/accounts`);
    expect(req.request.method).toBe('GET');
    req.flush([account]);
  });

  // AC-005-06
  it('encodes the account number in the path', () => {
    service.get('a/b ?').subscribe();

    httpMock.expectOne(`${environment.apiUrl}/accounts/a%2Fb%20%3F`).flush({});
  });

  // AC-005-06
  it('get() calls GET /accounts/{number}', () => {
    service.get('0000000001').subscribe((result) => expect(result).toEqual(account));

    const req = httpMock.expectOne(`${environment.apiUrl}/accounts/0000000001`);
    expect(req.request.method).toBe('GET');
    req.flush(account);
  });

  // AC-005-03
  it('open() posts {type, currency}', () => {
    service.open({ type: 'CAJA_AHORRO', currency: 'ARS' }).subscribe((result) => expect(result).toEqual(account));

    const req = httpMock.expectOne(`${environment.apiUrl}/accounts`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ type: 'CAJA_AHORRO', currency: 'ARS' });
    req.flush(account, { status: 201, statusText: 'Created' });
  });

  // AC-005-06
  it('entries() calls GET /accounts/{number}/entries with page and size params', () => {
    const page: Page<LedgerEntryResponse> = { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };

    service.entries('0000000001', 0, 20).subscribe((result) => expect(result).toEqual(page));

    const req = httpMock.expectOne(
      (request) => request.url === `${environment.apiUrl}/accounts/0000000001/entries`
    );
    expect(req.request.params.get('page')).toBe('0');
    expect(req.request.params.get('size')).toBe('20');
    req.flush(page);
  });

  // AC-005-03
  it('deposit() posts {amount, description} to /deposits', () => {
    const entry: LedgerEntryResponse = {
      id: '1',
      entryType: 'DEPOSIT',
      amount: '100.00',
      balanceAfter: '100.00',
      description: 'test',
      reference: null,
      recordedAt: '2026-01-01T00:00:00Z'
    };

    service.deposit('0000000001', { amount: '100.00', description: 'test' }).subscribe((result) => expect(result).toEqual(entry));

    const req = httpMock.expectOne(`${environment.apiUrl}/accounts/0000000001/deposits`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ amount: '100.00', description: 'test' });
    req.flush(entry, { status: 201, statusText: 'Created' });
  });

  // AC-005-03
  it('withdraw() posts {amount, description} to /withdrawals', () => {
    const entry: LedgerEntryResponse = {
      id: '2',
      entryType: 'WITHDRAWAL',
      amount: '50.00',
      balanceAfter: '50.00',
      description: null,
      reference: null,
      recordedAt: '2026-01-01T00:00:00Z'
    };

    service.withdraw('0000000001', { amount: '50.00' }).subscribe((result) => expect(result).toEqual(entry));

    const req = httpMock.expectOne(`${environment.apiUrl}/accounts/0000000001/withdrawals`);
    expect(req.request.method).toBe('POST');
    req.flush(entry, { status: 201, statusText: 'Created' });
  });
});
