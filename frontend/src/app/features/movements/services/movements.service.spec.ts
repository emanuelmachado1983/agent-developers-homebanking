import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../../environments/environment';
import { MovementsService } from './movements.service';

describe('MovementsService', () => {
  let service: MovementsService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(MovementsService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('list sends every filter, repeats entryType and pages', () => {
    service
      .list(
        {
          accountNumber: '0000000001',
          from: '2026-12-01T03:00:00.000Z',
          to: '2026-12-13T03:00:00.000Z',
          entryTypes: ['DEPOSIT', 'TRANSFER_IN']
        },
        2,
        50
      )
      .subscribe();

    const req = httpMock.expectOne((r) => r.url === `${environment.apiUrl}/movements`);
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('accountNumber')).toBe('0000000001');
    expect(req.request.params.get('from')).toBe('2026-12-01T03:00:00.000Z');
    expect(req.request.params.get('to')).toBe('2026-12-13T03:00:00.000Z');
    expect(req.request.params.getAll('entryType')).toEqual(['DEPOSIT', 'TRANSFER_IN']);
    expect(req.request.params.get('page')).toBe('2');
    expect(req.request.params.get('size')).toBe('50');
    req.flush({ content: [], page: 2, size: 50, totalElements: 0, totalPages: 0 });
  });

  it('list leaves out the optional params that are empty', () => {
    service.list({ accountNumber: null, entryTypes: [] }, 0, 20).subscribe();

    const req = httpMock.expectOne((r) => r.url === `${environment.apiUrl}/movements`);
    expect(req.request.params.keys().sort()).toEqual(['page', 'size']);
    req.flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
  });

  it('summary uses the same filters, without paging', () => {
    service.summary({ accountNumber: '0000000001', from: '2026-12-01T03:00:00.000Z', entryTypes: ['WITHDRAWAL'] }).subscribe();

    const req = httpMock.expectOne((r) => r.url === `${environment.apiUrl}/movements/summary`);
    expect(req.request.params.get('accountNumber')).toBe('0000000001');
    expect(req.request.params.get('from')).toBe('2026-12-01T03:00:00.000Z');
    expect(req.request.params.has('to')).toBeFalse();
    expect(req.request.params.getAll('entryType')).toEqual(['WITHDRAWAL']);
    expect(req.request.params.has('page')).toBeFalse();
    req.flush({ totals: [] });
  });
});
