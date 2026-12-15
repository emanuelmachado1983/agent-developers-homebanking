import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { Subject, finalize, of } from 'rxjs';
import { LoanResponse, LoanStatus } from '../../../../core/api/models';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { ARS_ACCOUNT, installment, loan, problem } from '../../../../../testing/loan-fixtures';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { LoansService } from '../../services/loans.service';
import { LoanDetailComponent } from './loan-detail.component';

describe('LoanDetailComponent', () => {
  let fixture: ComponentFixture<LoanDetailComponent>;
  let component: LoanDetailComponent;
  let polls: Subject<LoanResponse>[];
  let unsubscribed: number;
  let pollSpy: jasmine.Spy;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return (root().textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' ');
  }

  function chip(): string {
    return (root().querySelector('app-loan-status-chip')?.textContent ?? '').trim();
  }

  function emit(value: LoanResponse, complete = false): void {
    polls[polls.length - 1].next(value);
    if (complete) {
      polls[polls.length - 1].complete();
    }
    fixture.detectChanges();
  }

  function fail(error: HttpErrorResponse): void {
    polls[polls.length - 1].error(error);
    fixture.detectChanges();
  }

  function setup(lang: 'es' | 'en' = 'es'): void {
    polls = [];
    unsubscribed = 0;
    pollSpy = jasmine.createSpy('pollWhileInProgress').and.callFake(() => {
      const subject = new Subject<LoanResponse>();
      polls.push(subject);
      return subject.pipe(finalize(() => unsubscribed++));
    });

    TestBed.configureTestingModule({
      imports: [LoanDetailComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting(lang),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: 'loan-1' }) } } },
        { provide: LoansService, useValue: { pollWhileInProgress: pollSpy } },
        { provide: AccountsService, useValue: { list: () => of([ARS_ACCOUNT]) } }
      ]
    });
    fixture = TestBed.createComponent(LoanDetailComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  beforeEach(() => setup());

  it('shows a loading state until the first answer', () => {
    expect(text()).toContain('Buscando tu préstamo');
    expect(root().querySelector('.hb-skeleton')).not.toBeNull();
  });

  // AC-015-06
  const CHIPS: [LoanStatus, string][] = [
    ['PENDING', 'Procesando…'],
    ['ACTIVE', 'Activo'],
    ['PAID_OFF', 'Pagado'],
    ['FAILED', 'Rechazado'],
    ['REQUIRES_ATTENTION', 'En revisión']
  ];
  for (const [status, label] of CHIPS) {
    it(`shows the chip "${label}" for ${status}`, () => {
      emit(loan(status));
      expect(chip()).toContain(label);
    });
  }

  it('always shows amount, term with rate, installment, totals, account and dates', () => {
    emit(loan('ACTIVE'));
    const t = text();
    for (const expected of ['$ 10.000,00', '6 meses · TNA 60,00 %', '$ 1.850,50', '$ 1.103,00', '$ 11.103,00', 'Caja de ahorro', '0000 000 001', 'Acreditado el']) {
      expect(t).withContext(expected).toContain(expected);
    }
  });

  // AC-015-06, D-015-03
  for (const status of ['ACTIVE', 'PAID_OFF', 'REQUIRES_ATTENTION'] as const) {
    it(`shows progress, outstanding principal and next installment in ${status}`, () => {
      emit(loan(status));
      const t = text();
      expect(t).toContain('Cuotas pagas: 2 de 6');
      expect(t).toContain('Capital pendiente');
      expect(t).toContain('$ 6.666,67');
      expect(t).toContain('Próxima cuota');
      expect(root().querySelector('mat-progress-bar')).not.toBeNull();
    });
  }

  // AC-015-06, D-015-03
  for (const status of ['PENDING', 'FAILED'] as const) {
    it(`hides progress, outstanding principal and next installment in ${status}, whatever the API sends`, () => {
      emit(loan(status, { paidInstallments: 3, outstandingPrincipal: '1234.00', nextInstallment: installment(4, 'SCHEDULED') }));
      const t = text();
      expect(t).not.toContain('Cuotas pagas');
      expect(t).not.toContain('Capital pendiente');
      expect(t).not.toContain('Próxima cuota');
      expect(t).not.toContain('$ 1.234,00');
      expect(root().querySelector('mat-progress-bar')).toBeNull();
    });

    it(`shows the schedule of ${status} as a plan, without due dates or installment chips`, () => {
      emit(loan(status));
      expect(text()).toContain('Plan de cuotas');
      expect(root().querySelectorAll('app-loan-schedule tbody tr').length).toBe(6);
      expect(root().querySelector('app-loan-schedule .hb-inst-chip')).toBeNull();
      expect(root().querySelector('app-loan-schedule thead')?.textContent).not.toContain('Vencimiento');
    });
  }

  // AC-015-06
  it('highlights an overdue next installment with the badge and the insufficient-funds message', () => {
    emit(loan('ACTIVE', { nextInstallment: installment(3, 'OVERDUE', { lastFailureReason: 'INSUFFICIENT_FUNDS', attempts: 2 }) }));

    const next = (root().querySelector('.hb-next')?.textContent ?? '').replace(/\u00A0/g, ' ');
    expect(next).toContain('Vencida');
    expect(next).toContain('3 de 6');
    expect(next).toContain('$ 1.850,50');
    expect(next).toContain(
      'No pudimos debitar la cuota por saldo insuficiente. La vamos a reintentar automáticamente; depositá en tu cuenta para pagarla.'
    );
  });

  it('uses a generic overdue message when the API gives no reason, and no badge when it is not overdue', () => {
    emit(loan('ACTIVE', { nextInstallment: installment(3, 'SCHEDULED', { overdue: true }) }));
    expect(root().querySelector('.hb-next')?.textContent).toContain('No pudimos debitar la cuota. La vamos a reintentar');

    emit(loan('ACTIVE', { nextInstallment: installment(3, 'SCHEDULED') }));
    expect(root().querySelector('.hb-next')?.textContent).not.toContain('Vencida');
    expect(root().querySelector('.hb-next__message')).toBeNull();
  });

  it('shows no next-installment block when there is none', () => {
    emit(loan('PAID_OFF', { nextInstallment: null, paidInstallments: 6, outstandingPrincipal: '0.00' }));
    expect(root().querySelector('.hb-next')).toBeNull();
  });

  // AC-015-06
  it('shows one chip per installment: paid (with date), upcoming, collecting and overdue (also overdue:true on SCHEDULED)', () => {
    emit(
      loan('ACTIVE', {
        installments: [
          installment(1, 'PAID'),
          installment(2, 'SCHEDULED', { overdue: true }),
          installment(3, 'COLLECTING'),
          installment(4, 'OVERDUE'),
          installment(5, 'SCHEDULED'),
          installment(6, 'SCHEDULED')
        ]
      })
    );

    const rows = Array.from(root().querySelectorAll('app-loan-schedule tbody tr'));
    // The chip text starts with the icon name.
    const labels = rows.map((r) => (r.querySelector('.hb-inst-chip')?.textContent ?? '').trim().split(' ').slice(1).join(' '));
    expect(labels).toEqual(['Pagada', 'Vencida', 'Cobrando…', 'Vencida', 'Pendiente', 'Pendiente']);
    expect(rows[0].textContent).toContain('Pagada el');
    expect(text()).toContain('Cronograma');
    expect(root().querySelector('app-loan-schedule thead')?.textContent).toContain('Vencimiento');
  });

  it('renders a 36-installment schedule without nested scroll areas', () => {
    const many = Array.from({ length: 36 }, (_, i) => installment(i + 1, 'SCHEDULED'));
    emit(loan('ACTIVE', { termMonths: 36, installments: many }));
    expect(root().querySelectorAll('app-loan-schedule tbody tr').length).toBe(36);
    expect(root().querySelectorAll('app-loan-schedule li').length).toBe(36);
  });

  // AC-015-06
  it('polls while PENDING, announces the change politely and stops showing the spinner when it ends', () => {
    emit(loan('PENDING'));
    expect(pollSpy).toHaveBeenCalledOnceWith('loan-1');
    expect(root().querySelector('mat-spinner')).not.toBeNull();
    expect(root().querySelector('mat-card')?.getAttribute('aria-live')).toBe('polite');

    emit(loan('ACTIVE'), true);
    expect(chip()).toContain('Activo');
    expect(root().querySelector('mat-card mat-spinner')).toBeNull();
  });

  it('stops polling when the user leaves the screen', () => {
    emit(loan('PENDING'));
    fixture.destroy();
    expect(unsubscribed).toBe(1);
  });

  // AC-015-06
  it('after the 30 s of polling with the loan still PENDING it says so and offers "Actualizar", which polls again', () => {
    emit(loan('PENDING'), true);

    expect(text()).toContain('Está tardando más de lo normal');
    const refresh = Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes('Actualizar'))!;
    refresh.click();
    expect(pollSpy).toHaveBeenCalledTimes(2);
  });

  it('after the polling ended on a COLLECTING installment it also offers "Actualizar"', () => {
    emit(loan('ACTIVE', { nextInstallment: installment(3, 'COLLECTING') }), true);
    expect(Array.from(root().querySelectorAll('button')).some((b) => (b.textContent ?? '').includes('Actualizar'))).toBeTrue();
  });

  // AC-015-06
  it('FAILED: shows the readable reason and "Intentar de nuevo" with account, amount and term', () => {
    emit(loan('FAILED', { failureReason: 'ACCOUNT_NOT_FOUND', termMonths: 12, amount: '25000.00' }));

    expect(text()).toContain('No encontramos esa cuenta.');
    const retry = Array.from(root().querySelectorAll<HTMLAnchorElement>('a')).find((a) => (a.textContent ?? '').includes('Intentar de nuevo'))!;
    expect(retry.getAttribute('href')).toBe('/loans/new?account=0000000001&amount=25000.00&term=12');
  });

  it('FAILED without a reason, or with an unknown one, never shows a raw code as the message', () => {
    emit(loan('FAILED', { failureReason: null }));
    expect(text()).toContain('No se pudo otorgar el préstamo.');
    emit(loan('FAILED', { failureReason: 'WEIRD' }));
    expect(text()).toContain('No se pudo otorgar el préstamo (WEIRD).');
  });

  it('REQUIRES_ATTENTION: neutral message and no technical reason', () => {
    emit(loan('REQUIRES_ATTENTION'));
    expect(text()).toContain('Estamos revisando este préstamo; tu dinero está seguro');
    expect(text()).not.toContain('INSTALLMENT');
  });

  it('PAID_OFF: celebration message and "Pedir otro préstamo" to /loans/new', () => {
    emit(loan('PAID_OFF', { nextInstallment: null, paidInstallments: 6 }));
    expect(text()).toContain('¡Terminaste de pagar este préstamo!');
    const another = Array.from(root().querySelectorAll<HTMLAnchorElement>('a')).find((a) => (a.textContent ?? '').includes('Pedir otro préstamo'))!;
    expect(another.getAttribute('href')).toBe('/loans/new');
    expect(text()).toContain('Cancelado el');
  });

  // AC-015-08
  it('404 LOAN_NOT_FOUND shows "No encontramos ese préstamo" with a link to the list', () => {
    fail(problem(404, 'LOAN_NOT_FOUND'));

    expect(text()).toContain('No encontramos ese préstamo');
    expect(root().querySelector('a[href="/loans"][mat-flat-button]')).not.toBeNull();
  });

  it('another error on the first load shows the message with "Reintentar"', () => {
    fail(problem(503, 'SERVICE_UNAVAILABLE'));
    expect(root().querySelector('[role="alert"]')?.textContent).toContain('El servicio no está disponible');
    Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes('Reintentar'))!.click();
    expect(pollSpy).toHaveBeenCalledTimes(2);
  });

  it('an error while polling keeps the loan on screen and offers to retry', () => {
    emit(loan('PENDING'));
    fail(problem(503, 'SERVICE_UNAVAILABLE'));

    expect(chip()).toContain('Procesando…');
    expect(text()).toContain('No pudimos actualizar el estado.');
    expect(component.pollError()).toBe('errors.SERVICE_UNAVAILABLE');
  });

  // AC-015-09
  it('is in English when the language is English', () => {
    TestBed.resetTestingModule();
    setup('en');
    emit(loan('ACTIVE', { nextInstallment: installment(3, 'OVERDUE', { lastFailureReason: 'INSUFFICIENT_FUNDS' }) }));

    expect(text()).toContain('Installments paid: 2 of 6');
    expect(text()).toContain('Next installment');
    expect(text()).toContain('Overdue');
    expect(text()).toContain('6 months · 60.00% APR');
    expect(chip()).toContain('Active');
  });
});
