import { HttpErrorResponse } from '@angular/common/http';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { By } from '@angular/platform-browser';
import { MatDateRangePicker } from '@angular/material/datepicker';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Subject, of, throwError } from 'rxjs';
import {
  AccountResponse,
  MovementResponse,
  MovementSummaryResponse,
  Page
} from '../../../../core/api/models';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { MovementsService } from '../../services/movements.service';
import { formatDay } from '../../utc-range';
import { MovementsComponent } from './movements.component';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';

const ACCOUNT: AccountResponse = {
  accountNumber: '0000000001',
  type: 'CAJA_AHORRO',
  currency: 'ARS',
  balance: '850.00',
  status: 'ACTIVE',
  openedAt: '2026-01-01T00:00:00Z'
};

function movement(overrides: Partial<MovementResponse> = {}): MovementResponse {
  return {
    entryId: 'e1',
    accountNumber: '0000000001',
    accountType: 'CAJA_AHORRO',
    currency: 'ARS',
    entryType: 'DEPOSIT',
    direction: 'CREDIT',
    amount: '1500.00',
    balanceAfter: '1500.00',
    description: null,
    recordedAt: '2026-12-12T14:03:22.104Z',
    transfer: null,
    fixedDepositId: null,
    paymentId: null,
    loanId: null,
    cardPaymentId: null,
    ...overrides
  };
}

function page(content: MovementResponse[]): Page<MovementResponse> {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

function problem(status: number, errorCode: string): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: { errorCode, status, title: '', type: '', detail: '' } });
}

describe('MovementsComponent', () => {
  let harness: RouterTestingHarness;
  let movements: { list: jasmine.Spy; summary: jasmine.Spy };
  let accounts: { list: jasmine.Spy };

  const summary: MovementSummaryResponse = {
    totals: [
      { currency: 'ARS', credits: '1500.00', debits: '200.00', net: '1300.00', count: 7 },
      { currency: 'USD', credits: '10.00', debits: '60.00', net: '-50.00', count: 2 }
    ]
  };

  async function open(url: string): Promise<HTMLElement> {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url, MovementsComponent);
    await settle();
    return root();
  }

  async function settle(): Promise<void> {
    await harness.fixture.whenStable();
    TestBed.inject(ApplicationRef).tick();
    harness.detectChanges();
  }

  function root(): HTMLElement {
    return harness.fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return (root().textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' ');
  }

  function component(): MovementsComponent {
    return harness.routeDebugElement!.componentInstance as MovementsComponent;
  }

  function lastListQuery(): { from?: string | null; to?: string | null; accountNumber?: string | null; entryTypes?: string[] } {
    return movements.list.calls.mostRecent().args[0];
  }

  function button(label: string): HTMLButtonElement | undefined {
    return Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes(label));
  }

  beforeEach(() => {
    movements = {
      list: jasmine.createSpy('list').and.returnValue(of(page([movement()]))),
      summary: jasmine.createSpy('summary').and.returnValue(of(summary))
    };
    accounts = { list: jasmine.createSpy('list').and.returnValue(of([ACCOUNT])) };
    TestBed.configureTestingModule({
      imports: [NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([{ path: 'movements', component: MovementsComponent }]),
        { provide: MovementsService, useValue: movements },
        { provide: AccountsService, useValue: accounts }
      ]
    });
  });

  // AC-007-01, AC-007-04
  it('loads the last 30 days including today as UTC instants of local midnights, newest first as the API returns', async () => {
    await open('/movements');

    const today = new Date();
    const from = new Date(today.getFullYear(), today.getMonth(), today.getDate() - 29);
    const dayAfter = new Date(today.getFullYear(), today.getMonth(), today.getDate() + 1);
    expect(lastListQuery().from).toBe(from.toISOString());
    expect(lastListQuery().to).toBe(dayAfter.toISOString());
    expect(movements.summary.calls.mostRecent().args[0].from).toBe(from.toISOString());
    expect(movements.list.calls.mostRecent().args.slice(1)).toEqual([0, 20]);
  });

  // AC-007-05
  it('shows one summary card per currency with sign and color on the net', async () => {
    await open('/movements');

    const cards = root().querySelectorAll('.hb-summary-card');
    expect(cards.length).toBe(2);
    expect(cards[0].textContent).toContain('Pesos (ARS)');
    expect(cards[0].textContent).toContain('Ingresos');
    expect(cards[0].textContent).toContain('Egresos');
    const arsNet = cards[0].querySelector('.hb-summary-card__net') as HTMLElement;
    expect(arsNet.classList).toContain('hb-amount--credit');
    expect((arsNet.textContent ?? '').replace(/[\s\u00A0]+/g, ' ').trim()).toMatch(/^\+ \$ 1\.300,00$/);
    const usdNet = cards[1].querySelector('.hb-summary-card__net') as HTMLElement;
    expect(usdNet.classList).toContain('hb-amount--debit');
    expect((usdNet.textContent ?? '').replace(/[\s\u00A0]+/g, ' ').trim()).toMatch(/^− US\$ 50,00$/);
    expect(cards[1].textContent).toContain('2');
  });

  // AC-007-02
  it('shows signed and colored amounts, account, label and description', async () => {
    movements.list.and.returnValue(
      of(
        page([
          movement({ entryId: 'a', description: 'Sueldo' }),
          movement({ entryId: 'b', entryType: 'WITHDRAWAL', direction: 'DEBIT', amount: '150.00', balanceAfter: '1350.00' })
        ])
      )
    );
    await open('/movements');

    const amounts = Array.from(root().querySelectorAll('.hb-movements-table .hb-signed-amount')) as HTMLElement[];
    expect(amounts.length).toBe(2);
    expect(amounts[0].classList).toContain('hb-amount--credit');
    expect(amounts[0].textContent?.replace(/[\s\u00A0]+/g, ' ').trim()).toBe('+ $ 1.500,00');
    expect(amounts[1].classList).toContain('hb-amount--debit');
    expect(amounts[1].textContent?.replace(/[\s\u00A0]+/g, ' ').trim()).toBe('− $ 150,00');
    const rows = text();
    expect(rows).toContain('Depósito');
    expect(rows).toContain('Retiro');
    expect(rows).toContain('Sueldo');
    expect(rows).toContain('Caja de ahorro ARS');
    expect(rows).toContain('0000 000 001');
  });

  it('shows only the grouped number when accountType is null', async () => {
    movements.list.and.returnValue(of(page([movement({ accountType: null })])));
    await open('/movements');

    const cell = root().querySelector('.hb-movements-table td:nth-child(2)') as HTMLElement;
    expect(cell.textContent?.replace(/[\s\u00A0]+/g, ' ').trim()).toBe('0000 000 001');
  });

  // AC-007-06
  it('shows the counterparty per entry type, the status chip and a link to the transfer', async () => {
    movements.list.and.returnValue(
      of(
        page([
          movement({
            entryId: 'o',
            entryType: 'TRANSFER_OUT',
            direction: 'DEBIT',
            transfer: { transferId: 't-1', counterpartyAccountNumber: '0000000002', status: 'COMPLETED' }
          }),
          movement({
            entryId: 'i',
            entryType: 'TRANSFER_IN',
            transfer: { transferId: 't-2', counterpartyAccountNumber: '0000000003', status: 'FAILED' }
          }),
          movement({
            entryId: 'r',
            entryType: 'TRANSFER_REVERSAL',
            transfer: { transferId: 't-3', counterpartyAccountNumber: '0000000002', status: 'FAILED' }
          }),
          movement({
            entryId: 'p',
            entryType: 'TRANSFER_OUT',
            direction: 'DEBIT',
            transfer: { transferId: 't-4', counterpartyAccountNumber: null, status: 'IN_PROGRESS' }
          })
        ])
      )
    );
    await open('/movements');

    const infos = Array.from(root().querySelectorAll('.hb-movements-table .hb-movement-info')).map((e) =>
      (e.textContent ?? '').replace(/\s+/g, ' ')
    );
    expect(infos[0]).toContain('A 0000 000 002');
    expect(infos[0]).toContain('Completada');
    expect(infos[1]).toContain('De 0000 000 003');
    expect(infos[1]).toContain('Fallida');
    expect(infos[2]).toContain('Devolución de la transferencia a 0000 000 002');
    expect(infos[3]).toContain('Procesando…');
    expect(infos[3].match(/Procesando…/g)?.length).toBe(2); // counterparty text + chip

    const links = Array.from(root().querySelectorAll('.hb-movements-table a.hb-transfer-link')).map((a) => a.getAttribute('href'));
    expect(links).toEqual(['/transfers/t-1', '/transfers/t-2', '/transfers/t-3', '/transfers/t-4']);
  });

  // AC-011-07
  it('shows the fixed deposit labels and a link to the fixed deposit only on its movements', async () => {
    movements.list.and.returnValue(
      of(
        page([
          movement({ entryId: 'fd1', entryType: 'FIXED_DEPOSIT_DEBIT', direction: 'DEBIT', fixedDepositId: 'fd-1' }),
          movement({ entryId: 'fd2', entryType: 'FIXED_DEPOSIT_PAYOUT', direction: 'CREDIT', fixedDepositId: 'fd-1' }),
          movement({ entryId: 'd', entryType: 'DEPOSIT' })
        ])
      )
    );
    await open('/movements');

    const infos = Array.from(root().querySelectorAll('.hb-movements-table .hb-movement-info')).map((e) =>
      (e.textContent ?? '').replace(/\s+/g, ' ')
    );
    expect(infos[0]).toContain('Plazo fijo constituido');
    expect(infos[0]).toContain('Ver plazo fijo');
    expect(infos[1]).toContain('Cobro de plazo fijo');
    expect(infos[2]).not.toContain('Ver plazo fijo');
    const links = Array.from(root().querySelectorAll('.hb-movements-table a.hb-transfer-link')).map((a) => a.getAttribute('href'));
    expect(links).toEqual(['/fixed-deposits/fd-1', '/fixed-deposits/fd-1']);
  });

  // AC-013-06
  it('shows the payment label and the backend description, with a link to the payment only on its movements', async () => {
    movements.list.and.returnValue(
      of(
        page([
          movement({ entryId: 'p1', entryType: 'PAYMENT_DEBIT', direction: 'DEBIT', description: 'Northern Electric 00123456', paymentId: 'pay-1' }),
          movement({ entryId: 'd', entryType: 'DEPOSIT' })
        ])
      )
    );
    await open('/movements');

    const infos = Array.from(root().querySelectorAll('.hb-movements-table .hb-movement-info')).map((e) =>
      (e.textContent ?? '').replace(/\s+/g, ' ')
    );
    expect(infos[0]).toContain('Pago de servicio');
    expect(infos[0]).toContain('Northern Electric 00123456');
    expect(infos[0]).toContain('Ver pago');
    expect(infos[1]).not.toContain('Ver pago');
    const links = Array.from(root().querySelectorAll('.hb-movements-table a.hb-transfer-link')).map((a) => a.getAttribute('href'));
    expect(links).toEqual(['/payments/pay-1']);
  });

  // AC-013-06
  it('offers the payment entry type in the type filter and reads it from the URL', async () => {
    await open('/movements?type=PAYMENT_DEBIT');

    expect(component().typeOptions).toContain('PAYMENT_DEBIT');
    expect(lastListQuery().entryTypes).toEqual(['PAYMENT_DEBIT']);
  });

  // AC-015-07
  it('shows the loan labels and the backend description, with a link to the loan only on its movements', async () => {
    movements.list.and.returnValue(
      of(
        page([
          movement({ entryId: 'l1', entryType: 'LOAN_DISBURSEMENT', direction: 'CREDIT', description: 'Loan disbursement', loanId: 'loan-1' }),
          movement({ entryId: 'l2', entryType: 'LOAN_INSTALLMENT', direction: 'DEBIT', description: 'Loan installment 1 of 6', loanId: 'loan-1' }),
          movement({ entryId: 'd', entryType: 'DEPOSIT' })
        ])
      )
    );
    await open('/movements');

    const infos = Array.from(root().querySelectorAll('.hb-movements-table .hb-movement-info')).map((e) =>
      (e.textContent ?? '').replace(/\s+/g, ' ')
    );
    expect(infos[0]).toContain('Acreditación de préstamo');
    expect(infos[0]).toContain('Loan disbursement');
    expect(infos[0]).toContain('Ver préstamo');
    expect(infos[1]).toContain('Cuota de préstamo');
    expect(infos[2]).not.toContain('Ver préstamo');
    const links = Array.from(root().querySelectorAll('.hb-movements-table a.hb-transfer-link')).map((a) => a.getAttribute('href'));
    expect(links).toEqual(['/loans/loan-1', '/loans/loan-1']);
  });

  // AC-017-09
  it('shows "Pago de tarjeta" with a link to the card payment only on its movements', async () => {
    movements.list.and.returnValue(
      of(
        page([
          movement({ entryId: 'c1', entryType: 'CARD_PAYMENT', direction: 'DEBIT', description: 'Card payment', cardPaymentId: 'cp-1' }),
          movement({ entryId: 'd', entryType: 'DEPOSIT' })
        ])
      )
    );
    await open('/movements');

    const infos = Array.from(root().querySelectorAll('.hb-movements-table .hb-movement-info')).map((e) =>
      (e.textContent ?? '').replace(/\s+/g, ' ')
    );
    expect(infos[0]).toContain('Pago de tarjeta');
    expect(infos[0]).toContain('Ver pago');
    expect(infos[1]).not.toContain('Ver pago');
    const links = Array.from(root().querySelectorAll('.hb-movements-table a.hb-transfer-link')).map((a) => a.getAttribute('href'));
    expect(links).toEqual(['/cards/payments/cp-1']);
  });

  // AC-017-09
  it('offers the card payment entry type in the filter and reads it from the URL', async () => {
    await open('/movements?type=CARD_PAYMENT');

    expect(component().typeOptions).toContain('CARD_PAYMENT');
    expect(lastListQuery().entryTypes).toEqual(['CARD_PAYMENT']);
  });

  // AC-015-07
  it('offers the two loan entry types in the type filter and reads them from the URL', async () => {
    await open('/movements?type=LOAN_INSTALLMENT&type=LOAN_DISBURSEMENT');

    expect(component().typeOptions).toContain('LOAN_DISBURSEMENT');
    expect(component().typeOptions).toContain('LOAN_INSTALLMENT');
    expect(lastListQuery().entryTypes).toEqual(['LOAN_DISBURSEMENT', 'LOAN_INSTALLMENT']);
  });

  // AC-011-07
  it('offers the two fixed deposit entry types in the type filter and reads them from the URL', async () => {
    await open('/movements?type=FIXED_DEPOSIT_PAYOUT');

    expect(component().typeOptions).toContain('FIXED_DEPOSIT_DEBIT');
    expect(component().typeOptions).toContain('FIXED_DEPOSIT_PAYOUT');
    expect(lastListQuery().entryTypes).toEqual(['FIXED_DEPOSIT_PAYOUT']);
  });

  // AC-007-03
  it('reads the filters from the URL and sends them', async () => {
    await open('/movements?account=0000000001&from=2026-12-01&to=2026-12-10&type=DEPOSIT&type=TRANSFER_IN');

    const query = lastListQuery();
    expect(query.accountNumber).toBe('0000000001');
    expect(query.from).toBe(new Date(2026, 11, 1).toISOString());
    expect(query.to).toBe(new Date(2026, 11, 11).toISOString());
    expect(query.entryTypes).toEqual(['DEPOSIT', 'TRANSFER_IN']);
  });

  it('changing a filter replaces the URL, goes back to the first page and reloads', async () => {
    await open('/movements');
    const router = TestBed.inject(Router);
    component().onPageChange({ pageIndex: 2, pageSize: 50, length: 200 });
    expect(movements.list.calls.mostRecent().args.slice(1)).toEqual([2, 50]);

    component().setTypes(['TRANSFER_IN']);
    await settle();

    expect(router.url).toBe('/movements?type=TRANSFER_IN');
    expect(lastListQuery().entryTypes).toEqual(['TRANSFER_IN']);
    expect(movements.list.calls.mostRecent().args[1]).toBe(0);
    expect(movements.summary.calls.mostRecent().args[0].entryTypes).toEqual(['TRANSFER_IN']);
  });

  it('a preset writes the period to the URL', async () => {
    await open('/movements');

    component().applyPreset('thisMonth');
    await settle();

    const today = new Date();
    const first = formatDay(new Date(today.getFullYear(), today.getMonth(), 1));
    expect(TestBed.inject(Router).url).toContain(`from=${first}&to=${formatDay(today)}`);
  });

  // AC-007-09
  it('ignores malformed params, cleans the URL and never sends them', async () => {
    await open('/movements?from=ayer&to=2026-12-10&type=NOPE');

    expect(TestBed.inject(Router).url).toBe('/movements');
    for (const call of movements.list.calls.allArgs()) {
      expect(call[0].entryTypes).toEqual([]);
      expect(call[0].from).not.toContain('ayer');
    }
    expect(movements.list).toHaveBeenCalledTimes(1);
  });

  // AC-007-09
  it('an unknown account (404 ACCOUNT_NOT_FOUND) shows a message and resets the account filter', async () => {
    movements.list.and.callFake((query: { accountNumber?: string | null }) =>
      query.accountNumber ? throwError(() => problem(404, 'ACCOUNT_NOT_FOUND')) : of(page([movement()]))
    );
    movements.summary.and.callFake((query: { accountNumber?: string | null }) =>
      query.accountNumber ? throwError(() => problem(404, 'ACCOUNT_NOT_FOUND')) : of(summary)
    );

    await open('/movements?account=9999999999');

    expect(text()).toContain('No encontramos esa cuenta');
    expect(TestBed.inject(Router).url).toBe('/movements');
    expect(lastListQuery().accountNumber).toBeNull();
    expect(root().querySelectorAll('.hb-movements-table tr.mat-mdc-row').length).toBe(1);
  });

  // AC-007-08
  it('shows the first-time empty state with the default period', async () => {
    movements.list.and.returnValue(of(page([])));
    movements.summary.and.returnValue(of({ totals: [] }));
    await open('/movements');

    expect(text()).toContain('Todavía no tenés movimientos');
    expect(text()).toContain('Ir a mis cuentas');
  });

  it('shows the filtered empty state with "Limpiar filtros", which resets the URL', async () => {
    movements.list.and.returnValue(of(page([])));
    movements.summary.and.returnValue(of({ totals: [] }));
    await open('/movements?type=DEPOSIT');

    expect(text()).toContain('No hay movimientos con estos filtros');
    const clear = Array.from(root().querySelectorAll('app-empty-state button')).find((b) => b.textContent?.includes('Limpiar filtros')) as HTMLButtonElement;
    clear.click();
    await settle();

    expect(TestBed.inject(Router).url).toBe('/movements');
  });

  // AC-007-08
  it('the list and the summary fail independently', async () => {
    movements.summary.and.returnValue(throwError(() => problem(503, 'SERVICE_UNAVAILABLE')));
    await open('/movements');

    expect(root().querySelectorAll('.hb-movements-table tr.mat-mdc-row').length).toBe(1);
    expect(root().querySelector('.hb-summary app-error-state')).not.toBeNull();
    expect(text()).toContain('El servicio no está disponible');

    movements.summary.and.returnValue(of(summary));
    movements.list.and.returnValue(throwError(() => problem(500, 'INTERNAL_ERROR')));
    button('Actualizar')!.click();
    await settle();

    expect(root().querySelector('.hb-summary app-error-state')).toBeNull();
    expect(root().querySelectorAll('.hb-summary-card').length).toBe(2);
    expect(text()).toContain('Algo salió mal de nuestro lado');
    expect(root().querySelector('.hb-movements-table')).toBeNull();
  });

  it('"Actualizar" reloads list and summary', async () => {
    await open('/movements');
    const listCalls = movements.list.calls.count();
    const summaryCalls = movements.summary.calls.count();

    button('Actualizar')!.click();
    await settle();

    expect(movements.list.calls.count()).toBe(listCalls + 1);
    expect(movements.summary.calls.count()).toBe(summaryCalls + 1);
  });

  // AC-007-11
  it('announces list updates politely', async () => {
    await open('/movements');

    const live = root().querySelector('p.hb-visually-hidden') as HTMLElement;
    expect(live.textContent).toContain('1 movimiento');
  });

  function typeDate(label: string, value: string): void {
    const input = root().querySelector(`input[aria-label="${label}"]`) as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new Event('change'));
    input.dispatchEvent(new Event('blur'));
  }

  // AC-007-03, AC-007-11
  it('typing only the start date applies the new period', async () => {
    await open('/movements?from=2026-12-01&to=2026-12-10');

    typeDate('Fecha desde', '05/12/2026');
    await settle();

    expect(TestBed.inject(Router).url).toContain('from=2026-12-05&to=2026-12-10');
    expect(lastListQuery().from).toBe(new Date(2026, 11, 5).toISOString());
    expect(movements.summary.calls.mostRecent().args[0].from).toBe(new Date(2026, 11, 5).toISOString());
  });

  // AC-007-03, AC-007-11
  it('typing only the end date applies the new period', async () => {
    await open('/movements?from=2026-12-01&to=2026-12-10');

    typeDate('Fecha hasta', '08/12/2026');
    await settle();

    expect(TestBed.inject(Router).url).toContain('from=2026-12-01&to=2026-12-08');
    expect(lastListQuery().to).toBe(new Date(2026, 11, 9).toISOString());
    expect(movements.summary.calls.mostRecent().args[0].to).toBe(new Date(2026, 11, 9).toISOString());
  });

  // AC-007-03, AC-007-11
  it('changing both dates applies the last valid period', async () => {
    await open('/movements?from=2026-12-01&to=2026-12-10');

    typeDate('Fecha desde', '02/12/2026');
    await settle();
    typeDate('Fecha hasta', '04/12/2026');
    await settle();

    expect(TestBed.inject(Router).url).toContain('from=2026-12-02&to=2026-12-04');
    expect(lastListQuery().from).toBe(new Date(2026, 11, 2).toISOString());
    expect(lastListQuery().to).toBe(new Date(2026, 11, 5).toISOString());
  });

  // AC-007-03
  it('a calendar selection is applied once, when the picker closes with start and end', async () => {
    await open('/movements?from=2026-12-01&to=2026-12-10');
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.callThrough();
    const listCalls = movements.list.calls.count();

    component().onPickerOpened();
    component().range.controls.start.setValue(new Date(2026, 11, 3));
    component().range.controls.end.setValue(null);
    component().onRangeInputChange();
    await settle();
    expect(navigate).not.toHaveBeenCalled();
    expect(movements.list.calls.count()).toBe(listCalls);

    component().range.controls.end.setValue(new Date(2026, 11, 9));
    component().onRangeInputChange();
    expect(navigate).not.toHaveBeenCalled();
    component().onPickerClosed();
    await settle();

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(TestBed.inject(Router).url).toContain('from=2026-12-03&to=2026-12-09');
    expect(movements.list.calls.count()).toBe(listCalls + 1);
    expect(lastListQuery().from).toBe(new Date(2026, 11, 3).toISOString());
    expect(lastListQuery().to).toBe(new Date(2026, 11, 10).toISOString());
  });

  // AC-007-03
  it('closing the picker without an end date applies nothing', async () => {
    await open('/movements?from=2026-12-01&to=2026-12-10');
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.callThrough();

    component().onPickerOpened();
    component().range.controls.start.setValue(new Date(2026, 11, 3));
    component().range.controls.end.setValue(null);
    component().onPickerClosed();

    expect(navigate).not.toHaveBeenCalled();
  });

  // AC-007-03
  it('a start date after the end date applies nothing and shows the error', async () => {
    await open('/movements?from=2026-12-01&to=2026-12-10');
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.callThrough();
    const listCalls = movements.list.calls.count();

    typeDate('Fecha desde', '11/12/2026');
    await settle();

    expect(navigate).not.toHaveBeenCalled();
    expect(movements.list.calls.count()).toBe(listCalls);
    expect(component().range.invalid).toBeTrue();
    expect(text()).toContain('La fecha desde no puede ser posterior a la fecha hasta');
  });

  // AC-007-03
  it('a cleared end date applies nothing and asks for it', async () => {
    await open('/movements?from=2026-12-01&to=2026-12-10');
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.callThrough();
    const listCalls = movements.list.calls.count();

    typeDate('Fecha hasta', '');
    await settle();

    expect(navigate).not.toHaveBeenCalled();
    expect(movements.list.calls.count()).toBe(listCalls);
    expect(root().querySelector('mat-error')?.textContent).toContain('Completá la fecha hasta');
  });

  // AC-007-03
  it('a cleared start date applies nothing and asks for it', async () => {
    await open('/movements?from=2026-12-01&to=2026-12-10');
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.callThrough();

    typeDate('Fecha desde', '');
    await settle();

    expect(navigate).not.toHaveBeenCalled();
    expect(root().querySelector('mat-error')?.textContent).toContain('Completá la fecha desde');
  });

  // AC-007-03, AC-007-08
  it('re-typing the default period does not turn it into an explicit filter', async () => {
    await open('/movements');
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.callThrough();
    const listCalls = movements.list.calls.count();
    const today = new Date();
    const from = new Date(today.getFullYear(), today.getMonth(), today.getDate() - 29);

    typeDate('Fecha desde', formatInput(from));
    await settle();
    typeDate('Fecha hasta', formatInput(today));
    await settle();

    expect(navigate).not.toHaveBeenCalled();
    expect(TestBed.inject(Router).url).toBe('/movements');
    expect(movements.list.calls.count()).toBe(listCalls);
    expect(button('Limpiar filtros')).toBeUndefined();
  });

  // ---------- Real date range picker (template bindings (opened)/(closed)/(dateChange)) ----------

  function formatInput(date: Date): string {
    const pad = (n: number) => String(n).padStart(2, '0');
    return `${pad(date.getDate())}/${pad(date.getMonth() + 1)}/${date.getFullYear()}`;
  }

  function picker(): MatDateRangePicker<Date> {
    return harness.routeDebugElement!.query(By.directive(MatDateRangePicker)).componentInstance as MatDateRangePicker<Date>;
  }

  async function openPickerWithToggle(): Promise<void> {
    (root().querySelector('mat-datepicker-toggle button') as HTMLButtonElement).click();
    await settle();
    expect(picker().opened).toBeTrue();
  }

  async function pressEscape(): Promise<void> {
    const event = new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true });
    // Material reads the legacy keyCode (27), which the KeyboardEvent constructor cannot set.
    Object.defineProperty(event, 'keyCode', { get: () => 27 });
    (document.querySelector('.mat-datepicker-content') as HTMLElement).dispatchEvent(event);
    await settle();
  }

  async function clickDay(day: number): Promise<void> {
    const cell = Array.from(document.querySelectorAll<HTMLElement>('.mat-calendar-body-cell')).find(
      (c) => c.querySelector('.mat-calendar-body-cell-content')?.textContent?.trim() === String(day)
    );
    cell!.click();
    await settle();
  }

  function inputValue(label: string): string {
    return (root().querySelector(`input[aria-label="${label}"]`) as HTMLInputElement).value;
  }

  // AC-007-01, AC-007-03
  it('opening the calendar and closing it with Esc on /movements applies nothing', async () => {
    await open('/movements');
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.callThrough();
    const listCalls = movements.list.calls.count();
    const summaryCalls = movements.summary.calls.count();
    const before = [inputValue('Fecha desde'), inputValue('Fecha hasta')];

    await openPickerWithToggle();
    await pressEscape();

    expect(picker().opened).toBeFalse();
    expect(navigate).not.toHaveBeenCalled();
    expect(TestBed.inject(Router).url).toBe('/movements');
    expect(movements.list.calls.count()).toBe(listCalls);
    expect(movements.summary.calls.count()).toBe(summaryCalls);
    expect(button('Limpiar filtros')).toBeUndefined();
    expect([inputValue('Fecha desde'), inputValue('Fecha hasta')]).toEqual(before);
  });

  // AC-007-03
  it('dismissing the calendar (backdrop or toggle) on /movements applies nothing', async () => {
    await open('/movements');
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.callThrough();
    const listCalls = movements.list.calls.count();

    await openPickerWithToggle();
    picker().close();
    await settle();

    expect(navigate).not.toHaveBeenCalled();
    expect(TestBed.inject(Router).url).toBe('/movements');
    expect(movements.list.calls.count()).toBe(listCalls);
  });

  // AC-007-08
  it('opening and closing the calendar keeps the first-time empty state', async () => {
    movements.list.and.returnValue(of(page([])));
    movements.summary.and.returnValue(of({ totals: [] }));
    await open('/movements');

    await openPickerWithToggle();
    await pressEscape();

    expect(TestBed.inject(Router).url).toBe('/movements');
    expect(text()).toContain('Todavía no tenés movimientos');
    expect(root().querySelector('app-empty-state')?.textContent).not.toContain('No hay movimientos con estos filtros');
    expect(button('Limpiar filtros')).toBeUndefined();
  });

  // AC-007-09
  it('opening and closing the calendar keeps the unknown-account notice', async () => {
    movements.list.and.callFake((query: { accountNumber: string | null }) =>
      query.accountNumber ? throwError(() => problem(404, 'ACCOUNT_NOT_FOUND')) : of(page([movement()]))
    );
    await open('/movements?account=0000000009');
    expect(text()).toContain('No encontramos esa cuenta');

    await openPickerWithToggle();
    await pressEscape();

    expect(TestBed.inject(Router).url).toBe('/movements');
    expect(text()).toContain('No encontramos esa cuenta');
  });

  // AC-007-03
  it('picking only a start and pressing Esc applies nothing and shows the applied period again', async () => {
    await open('/movements?from=2026-12-01&to=2026-12-10');
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.callThrough();
    const listCalls = movements.list.calls.count();

    await openPickerWithToggle();
    await clickDay(3);
    expect(component().range.controls.end.value).toBeNull();
    await pressEscape();

    expect(navigate).not.toHaveBeenCalled();
    expect(movements.list.calls.count()).toBe(listCalls);
    expect(inputValue('Fecha desde')).toBe('01/12/2026');
    expect(inputValue('Fecha hasta')).toBe('10/12/2026');
    expect(root().querySelector('mat-error')).toBeNull();
  });

  // AC-007-03
  it('picking start and end in the calendar applies the period once', async () => {
    await open('/movements?from=2026-12-01&to=2026-12-10');
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.callThrough();
    const listCalls = movements.list.calls.count();
    const summaryCalls = movements.summary.calls.count();

    await openPickerWithToggle();
    await clickDay(3);
    expect(navigate).not.toHaveBeenCalled();
    await clickDay(9);
    await settle();

    expect(picker().opened).toBeFalse();
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(TestBed.inject(Router).url).toContain('from=2026-12-03&to=2026-12-09');
    expect(movements.list.calls.count()).toBe(listCalls + 1);
    expect(movements.summary.calls.count()).toBe(summaryCalls + 1);
  });

  // AC-007-03
  it('an invalid typed date applies nothing and shows the error', async () => {
    await open('/movements?from=2026-12-01&to=2026-12-10');
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.callThrough();
    const listCalls = movements.list.calls.count();

    typeDate('Fecha desde', 'abc');
    await settle();

    expect(navigate).not.toHaveBeenCalled();
    expect(movements.list.calls.count()).toBe(listCalls);
    expect(component().range.controls.start.hasError('matDatepickerParse')).toBeTrue();
    expect(text()).toContain('Ingresá una fecha válida (dd/mm/aaaa)');
  });

  // AC-007-03
  it('a date after today applies nothing and shows the error', async () => {
    await open('/movements?from=2026-12-01&to=2026-12-10');
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.callThrough();
    const listCalls = movements.list.calls.count();

    typeDate('Fecha hasta', '31/12/2999');
    await settle();

    expect(navigate).not.toHaveBeenCalled();
    expect(movements.list.calls.count()).toBe(listCalls);
    expect(text()).toContain('La fecha no puede ser posterior a hoy');
  });

  it('a response arriving after the component is destroyed does not navigate', async () => {
    const late = new Subject<Page<MovementResponse>>();
    movements.list.and.returnValue(late);
    await open('/movements?account=0000000001');
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.callThrough();

    harness.fixture.destroy();
    late.error(problem(404, 'ACCOUNT_NOT_FOUND'));

    expect(navigate).not.toHaveBeenCalled();
  });
});
