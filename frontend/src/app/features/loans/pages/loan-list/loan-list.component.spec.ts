import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { LoanResponse, Page } from '../../../../core/api/models';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { ARS_ACCOUNT, installment, loan, problem } from '../../../../../testing/loan-fixtures';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { LoansService } from '../../services/loans.service';
import { LoanListComponent } from './loan-list.component';

function page(content: LoanResponse[], total = content.length): Page<LoanResponse> {
  return { content, page: 0, size: 20, totalElements: total, totalPages: 1 };
}

describe('LoanListComponent', () => {
  let fixture: ComponentFixture<LoanListComponent>;
  let component: LoanListComponent;
  let service: { list: jasmine.Spy };

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return (root().textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' ');
  }

  function create(): void {
    fixture = TestBed.createComponent(LoanListComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  beforeEach(() => {
    service = { list: jasmine.createSpy('list').and.returnValue(of(page([]))) };
    TestBed.configureTestingModule({
      imports: [LoanListComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: LoansService, useValue: service },
        { provide: AccountsService, useValue: { list: () => of([ARS_ACCOUNT]) } }
      ]
    });
  });

  // AC-015-08
  it('empty: message and "Pedir un préstamo" to /loans/new', () => {
    create();

    expect(text()).toContain('Todavía no pediste préstamos');
    const links = Array.from(root().querySelectorAll<HTMLAnchorElement>('a[href="/loans/new"]'));
    expect(links.length).toBe(2);
    expect(links.every((a) => (a.textContent ?? '').includes('Pedir un préstamo'))).toBeTrue();
  });

  // AC-015-08
  it('error: message with "Reintentar" that loads again', () => {
    service.list.and.returnValues(throwError(() => problem(503, 'SERVICE_UNAVAILABLE')), of(page([loan('ACTIVE')])));
    create();

    expect(component.state()).toBe('error');
    Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes('Reintentar'))!.click();
    fixture.detectChanges();
    expect(component.state()).toBe('loaded');
  });

  it('loads 20 per page by default and offers 20 / 50 / 100', () => {
    create();
    expect(service.list).toHaveBeenCalledWith(0, 20);
    expect(component.pageSizeOptions).toEqual([20, 50, 100]);
  });

  // AC-015-06, D-015-03
  it('shows progress and the next due date only for ACTIVE loans', () => {
    service.list.and.returnValue(
      of(
        page([
          loan('ACTIVE', { id: 'a' }),
          loan('PAID_OFF', { id: 'b', nextInstallment: null }),
          loan('PENDING', { id: 'c' }),
          loan('FAILED', { id: 'd' })
        ])
      )
    );
    create();

    const rows = Array.from(root().querySelectorAll('tr.hb-loan-row'));
    expect(rows.length).toBe(4);
    expect(rows[0].textContent).toContain('2/6 cuotas pagas');
    expect(rows[0].textContent).toContain('Próximo vencimiento');
    for (const row of rows.slice(1)) {
      expect(row.textContent).not.toContain('cuotas pagas');
      expect(row.textContent).not.toContain('Próximo vencimiento');
    }
  });

  it('renders amount, term, installment, account and status chip', () => {
    service.list.and.returnValue(of(page([loan('PENDING')])));
    create();

    const row = root().querySelector('tr.hb-loan-row')!;
    const t = (row.textContent ?? '').replace(/ /g, ' ');
    expect(t).toContain('$ 10.000,00');
    expect(t).toContain('6 meses');
    expect(t).toContain('$ 1.850,50');
    expect(t).toContain('Caja de ahorro');
    expect(t).toContain('0000 000 001');
    expect(row.querySelector('app-loan-status-chip')?.textContent).toContain('Procesando…');
  });

  it('marks an overdue next installment of an ACTIVE loan with the badge', () => {
    service.list.and.returnValue(of(page([loan('ACTIVE', { nextInstallment: installment(3, 'OVERDUE') })])));
    create();
    expect(root().querySelector('tr.hb-loan-row .hb-overdue-badge')?.textContent).toContain('Vencida');
  });

  it('the whole row and the card are links to the detail (keyboard focusable)', () => {
    service.list.and.returnValue(of(page([loan('ACTIVE', { id: 'loan-5' })])));
    create();
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);

    const row = root().querySelector<HTMLElement>('tr.hb-loan-row')!;
    expect(row.getAttribute('role')).toBe('link');
    expect(row.getAttribute('tabindex')).toBe('0');
    row.click();
    root().querySelector<HTMLElement>('mat-card.hb-loan-card')!.click();

    expect(navigate).toHaveBeenCalledWith(['/loans', 'loan-5']);
    expect(navigate).toHaveBeenCalledTimes(2);
  });

  // AC-015-10
  it('has a card per loan for mobile', () => {
    service.list.and.returnValue(of(page([loan('ACTIVE', { id: 'a' }), loan('FAILED', { id: 'b' })])));
    create();
    expect(root().querySelectorAll('mat-card.hb-loan-card').length).toBe(2);
  });
});
