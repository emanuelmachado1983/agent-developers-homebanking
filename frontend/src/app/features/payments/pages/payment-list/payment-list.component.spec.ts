import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { Page, PaymentResponse, PaymentStatus } from '../../../../core/api/models';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { PaymentsService } from '../../services/payments.service';
import { PAYMENT_PAGE_SIZES, PaymentListComponent } from './payment-list.component';

function payment(id: string, status: PaymentStatus, overrides: Partial<PaymentResponse> = {}): PaymentResponse {
  return {
    id,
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
    updatedAt: '2026-12-14T10:00:00Z',
    ...overrides
  };
}

function page(content: PaymentResponse[], totalElements = content.length): Page<PaymentResponse> {
  return { content, page: 0, size: 20, totalElements, totalPages: 1 };
}

describe('PaymentListComponent', () => {
  let fixture: ComponentFixture<PaymentListComponent>;
  let component: PaymentListComponent;
  let service: { list: jasmine.Spy; billers: jasmine.Spy };

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return (root().textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' ');
  }

  function create(): void {
    fixture = TestBed.createComponent(PaymentListComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  beforeEach(() => {
    service = {
      list: jasmine.createSpy('list').and.returnValue(of(page([]))),
      billers: jasmine
        .createSpy('billers')
        .and.returnValue(of([{ id: 'northern-electric', name: 'Northern Electric', category: 'ELECTRICITY', currency: 'ARS', referencePattern: '\\d+' }]))
    };
    TestBed.configureTestingModule({
      imports: [PaymentListComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: PaymentsService, useValue: service },
        {
          provide: AccountsService,
          useValue: { list: () => of([{ accountNumber: '0000000001', type: 'CAJA_AHORRO', currency: 'ARS', balance: '1.00', status: 'ACTIVE', openedAt: '' }]) }
        }
      ]
    });
  });

  // AC-013-07
  it('shows a loading state while the page is loading', () => {
    service.list.and.returnValue(new Subject());
    create();

    expect(root().querySelector('mat-progress-bar')).not.toBeNull();
    expect(root().querySelector('.hb-skeleton')).not.toBeNull();
  });

  it('renders date, biller with category, reference, account, amount and status per row, and requests page 0 of 20', () => {
    service.list.and.returnValue(
      of(page([payment('a', 'COMPLETED'), payment('b', 'FAILED', { currency: 'USD', billerName: 'Atlas Insurance', billerId: 'atlas', amount: '50.00', customerReference: 'POL-1234567' })]))
    );
    create();

    expect(service.list).toHaveBeenCalledWith(0, 20);
    const rows = Array.from(root().querySelectorAll('tr.hb-pay-row')).map((r) => (r.textContent ?? '').replace(/\s+/g, ' '));
    expect(rows.length).toBe(2);
    expect(rows[0]).toContain('Northern Electric');
    expect(rows[0]).toContain('Electricidad');
    expect(rows[0]).toContain('00123456');
    expect(rows[0]).toContain('Caja de ahorro · ARS · 0000 000 001');
    expect(rows[0]).toContain('$ 15.000,00');
    expect(rows[0]).toContain('Pagado');
    expect(rows[1]).toContain('Atlas Insurance');
    expect(rows[1]).toContain('POL-1234567');
    expect(rows[1]).toContain('Rechazado');
  });

  // AC-013-09
  it('renders the same payments as cards (shown on mobile)', () => {
    service.list.and.returnValue(of(page([payment('a', 'COMPLETED')])));
    create();

    const cards = root().querySelectorAll('mat-card.hb-pay-card');
    expect(cards.length).toBe(1);
    expect(cards[0].textContent).toContain('Northern Electric');
  });

  it('the whole row and card go to the detail of the payment', () => {
    service.list.and.returnValue(of(page([payment('abc', 'COMPLETED')])));
    create();
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);

    (root().querySelector('tr.hb-pay-row') as HTMLElement).click();
    (root().querySelector('mat-card.hb-pay-card') as HTMLElement).click();

    expect(navigate).toHaveBeenCalledTimes(2);
    expect(navigate).toHaveBeenCalledWith(['/payments', 'abc']);
  });

  // AC-013-07
  it('empty: shows the message and the "Pagar un servicio" action', () => {
    create();

    expect(text()).toContain('Todavía no pagaste servicios');
    const action = Array.from(root().querySelectorAll('app-empty-state a')).find((a) => (a.textContent ?? '').includes('Pagar un servicio'));
    expect(action?.getAttribute('href')).toBe('/payments/new');
  });

  // AC-013-07
  it('error: shows the message and "Reintentar" loads again', () => {
    service.list.and.returnValue(throwError(() => new HttpErrorResponse({ status: 503, error: { errorCode: 'SERVICE_UNAVAILABLE' } })));
    create();

    expect(root().querySelector('app-error-state')).not.toBeNull();
    expect(text()).toContain('El servicio no está disponible');

    service.list.and.returnValue(of(page([payment('a', 'COMPLETED')])));
    (root().querySelector('app-error-state button') as HTMLButtonElement).click();
    fixture.detectChanges();

    expect(service.list).toHaveBeenCalledTimes(2);
    expect(root().querySelector('tr.hb-pay-row')).not.toBeNull();
  });

  it('paginates with 20 / 50 / 100 and reloads on a page change', () => {
    service.list.and.returnValue(of(page([payment('a', 'COMPLETED')], 45)));
    create();

    expect(PAYMENT_PAGE_SIZES).toEqual([20, 50, 100]);
    component.onPageChange({ pageIndex: 1, pageSize: 50, length: 45, previousPageIndex: 0 });
    expect(service.list).toHaveBeenCalledWith(1, 50);
  });

  it('has a "Pagar un servicio" button in the header', () => {
    service.list.and.returnValue(of(page([payment('a', 'COMPLETED')])));
    create();

    const link = root().querySelector('.hb-page-header a');
    expect(link?.getAttribute('href')).toBe('/payments/new');
    expect(link?.textContent).toContain('Pagar un servicio');
  });
});
