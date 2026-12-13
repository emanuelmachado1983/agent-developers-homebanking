import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { FixedDepositResponse, FixedDepositStatus, Page } from '../../../../core/api/models';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { FixedDepositsService } from '../../services/fixed-deposits.service';
import { FIXED_DEPOSIT_PAGE_SIZES, FixedDepositListComponent } from './fixed-deposit-list.component';

function deposit(id: string, status: FixedDepositStatus, overrides: Partial<FixedDepositResponse> = {}): FixedDepositResponse {
  return {
    id,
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
    updatedAt: '2026-12-13T10:00:00Z',
    ...overrides
  };
}

function page(content: FixedDepositResponse[], totalElements = content.length): Page<FixedDepositResponse> {
  return { content, page: 0, size: 20, totalElements, totalPages: 1 };
}

describe('FixedDepositListComponent', () => {
  let fixture: ComponentFixture<FixedDepositListComponent>;
  let component: FixedDepositListComponent;
  let service: { list: jasmine.Spy };

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return (root().textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' ');
  }

  function create(): void {
    fixture = TestBed.createComponent(FixedDepositListComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  beforeEach(() => {
    service = { list: jasmine.createSpy('list').and.returnValue(of(page([]))) };
    TestBed.configureTestingModule({
      imports: [FixedDepositListComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: FixedDepositsService, useValue: service },
        {
          provide: AccountsService,
          useValue: { list: () => of([{ accountNumber: '0000000001', type: 'CAJA_AHORRO', currency: 'ARS', balance: '1.00', status: 'ACTIVE', openedAt: '' }]) }
        }
      ]
    });
  });

  // AC-011-08
  it('shows a loading state while the page is loading', () => {
    service.list.and.returnValue(new Subject());
    create();

    expect(root().querySelector('mat-progress-bar')).not.toBeNull();
    expect(root().querySelector('.hb-skeleton')).not.toBeNull();
  });

  // AC-011-08
  it('renders account, amount, term and rate, maturity ("—" before it is active), payout and status per row', () => {
    service.list.and.returnValue(
      of(
        page([
          deposit('a', 'ACTIVE', { maturesAt: '2027-01-12T10:00:00Z' }),
          deposit('b', 'PENDING', { currency: 'USD', amount: '500.00', payoutAmount: '500.21', annualRate: '0.50' })
        ])
      )
    );
    create();

    const rows = Array.from(root().querySelectorAll('tr.hb-fd-row')).map((r) => (r.textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' '));
    expect(rows.length).toBe(2);
    expect(rows[0]).toContain('Caja de ahorro · ARS · 0000 000 001');
    expect(rows[0]).toContain('$ 100.000,00');
    expect(rows[0]).toContain('30 días · TNA 29,00 %');
    expect(rows[0]).toContain('/01/2027');
    expect(rows[0]).toContain('$ 102.383,56');
    expect(rows[0]).toContain('Vigente');
    expect(rows[1]).toContain('US$ 500,00');
    expect(rows[1]).toContain('TNA 0,50 %');
    expect(rows[1]).toContain('—');
    expect(rows[1]).toContain('Procesando…');
  });

  // AC-011-10
  it('has a card per deposit for mobile with the same data', () => {
    service.list.and.returnValue(of(page([deposit('a', 'PAID')])));
    create();

    const card = root().querySelector('.hb-fd-card')!;
    expect((card.textContent ?? '').replace(/ /g, ' ')).toContain('$ 100.000,00');
    expect(card.textContent).toContain('Pagado');
  });

  // AC-011-08
  it('the whole row and the card open the detail, also with the keyboard', () => {
    service.list.and.returnValue(of(page([deposit('abc', 'ACTIVE')])));
    create();
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);

    const row = root().querySelector<HTMLElement>('tr.hb-fd-row')!;
    expect(row.getAttribute('tabindex')).toBe('0');
    row.click();
    row.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter' }));
    root().querySelector<HTMLElement>('.hb-fd-card')!.click();

    expect(navigate).toHaveBeenCalledTimes(3);
    expect(navigate).toHaveBeenCalledWith(['/fixed-deposits', 'abc']);
  });

  // AC-011-08
  it('shows the empty state with the action to constitute a fixed deposit', () => {
    create();

    expect(text()).toContain('Todavía no tenés plazos fijos');
    const action = Array.from(root().querySelectorAll('a')).filter((a) => a.getAttribute('href') === '/fixed-deposits/new');
    expect(action.length).toBe(2); // header button + empty state
    expect(text()).toContain('Constituir plazo fijo');
  });

  // AC-011-08
  it('shows the error message of the errorCode with retry that loads again', () => {
    service.list.and.returnValue(throwError(() => new HttpErrorResponse({ status: 503, error: { errorCode: 'SERVICE_UNAVAILABLE', status: 503, title: 'Raw', type: '', detail: 'Raw' } })));
    create();

    expect(text()).toContain('El servicio no está disponible');
    expect(text()).not.toContain('Raw');

    service.list.and.returnValue(of(page([deposit('a', 'ACTIVE')])));
    Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes('Reintentar'))!.click();
    fixture.detectChanges();
    expect(root().querySelectorAll('tr.hb-fd-row').length).toBe(1);
  });

  it('is paginated with 20 / 50 / 100 and requests the chosen page', () => {
    service.list.and.returnValue(of(page([deposit('a', 'ACTIVE')], 120)));
    create();
    expect(service.list).toHaveBeenCalledWith(0, 20);
    expect(FIXED_DEPOSIT_PAGE_SIZES).toEqual([20, 50, 100]);
    expect(text()).toContain('Plazos fijos por página');

    component.onPageChange({ pageIndex: 1, pageSize: 50, length: 120 });
    expect(service.list).toHaveBeenCalledWith(1, 50);
  });
});
