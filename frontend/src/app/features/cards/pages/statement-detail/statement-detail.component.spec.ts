import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of, throwError } from 'rxjs';
import { StatementLine, StatementResponse } from '../../../../core/api/models';
import { card, lastStatement, statement } from '../../../../../testing/card-fixtures';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { problem } from '../../../../../testing/loan-fixtures';
import { CardsService } from '../../services/cards.service';
import { StatementDetailComponent } from './statement-detail.component';

const LINES: StatementLine[] = [
  { type: 'INSTALLMENT', date: '2026-11-12T12:00:00Z', amount: '3333.33', purchaseId: 'pu-1', merchantName: 'Urban Market', merchantCategory: 'SUPERMARKET', installmentNumber: 2, installments: 3, paymentId: null },
  { type: 'INSTALLMENT', date: '2026-11-13T12:00:00Z', amount: '1500.00', purchaseId: 'pu-2', merchantName: 'Casa Bistro', merchantCategory: 'RESTAURANT', installmentNumber: 1, installments: 1, paymentId: null },
  { type: 'PAYMENT', date: '2026-11-20T12:00:00Z', amount: '5000.00', purchaseId: null, merchantName: null, merchantCategory: null, installmentNumber: null, installments: null, paymentId: 'cp-7' },
  { type: 'INTEREST', date: '2026-12-10T12:00:00Z', amount: '433.33', purchaseId: null, merchantName: null, merchantCategory: null, installmentNumber: null, installments: null, paymentId: null }
];

describe('StatementDetailComponent', () => {
  let harness: RouterTestingHarness;
  let service: { loadCard: jasmine.Spy; statement: jasmine.Spy };

  async function open(): Promise<void> {
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/cards/statements/2', StatementDetailComponent);
    await harness.fixture.whenStable();
    TestBed.inject(ApplicationRef).tick();
    harness.detectChanges();
  }

  function root(): HTMLElement {
    return harness.routeNativeElement as HTMLElement;
  }

  function squash(value: string | null | undefined): string {
    return (value ?? '').replace(/\s+/g, '');
  }

  function has(expected: string): boolean {
    return squash(root().textContent).includes(squash(expected));
  }

  function withLines(lines: StatementLine[]): StatementResponse {
    return statement({ lines });
  }

  beforeEach(() => {
    service = {
      loadCard: jasmine.createSpy('loadCard').and.returnValue(of(card({ lastStatement: lastStatement({ number: 2, outstanding: '11500.00' }) }))),
      statement: jasmine.createSpy('statement').and.returnValue(of(withLines(LINES)))
    };
    TestBed.configureTestingModule({
      imports: [NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([{ path: 'cards/statements/:number', component: StatementDetailComponent }]),
        { provide: CardsService, useValue: service }
      ]
    });
  });

  // AC-017-07
  it('loads the statement of the URL and shows its header', async () => {
    await open();
    expect(service.statement).toHaveBeenCalledOnceWith('2');
    expect(has('Resumen 2')).toBeTrue();
    expect(has('Saldo anterior $ 11.500,00')).toBeTrue();
    expect(has('Intereses $ 433,33')).toBeTrue();
    expect(has('Cargos $ 10.000,00')).toBeTrue();
    expect(has('Saldo total $ 16.933,33')).toBeTrue();
    expect(has('Pago mínimo $ 3.386,67')).toBeTrue();
    expect(has('Vencimiento')).toBeTrue();
    expect(has('Período')).toBeTrue();
  });

  // AC-017-07
  it('shows the payments of the header as negative', async () => {
    await open();
    const payments = Array.from(root().querySelectorAll('.hb-summary dt')).find((dt) => dt.textContent?.includes('Pagos'))!.nextElementSibling!;
    expect(squash(payments.textContent)).toContain('−menos$5.000,00');
  });

  // AC-017-07
  it('shows the three line types', async () => {
    await open();
    const lines = Array.from(root().querySelectorAll('.hb-line')).map((l) => squash(l.textContent));
    expect(lines.length).toBe(4);
    expect(lines[0]).toContain('UrbanMarket');
    expect(lines[0]).toContain('Supermercado');
    expect(lines[0]).toContain('Cuota2de3');
    expect(lines[0]).toContain('$3.333,33');
    expect(lines[1]).toContain('CasaBistro');
    expect(lines[1]).toContain('1pago');
    expect(lines[2]).toContain('Pagorecibido');
    expect(lines[2]).toContain('$5.000,00');
    expect(lines[2]).toContain('−');
    expect(lines[3]).toContain('Interesesdefinanciación');
    expect(lines[3]).toContain('$433,33');
  });

  // AC-017-07
  it('links the payment line to the payment detail and shows it in the credit tone', async () => {
    await open();
    const link = root().querySelector<HTMLAnchorElement>('.hb-line--payment a')!;
    expect(link.getAttribute('href')).toBe('/cards/payments/cp-7');
    expect(root().querySelector('.hb-line--payment .hb-amount--credit')).not.toBeNull();
  });

  // AC-017-11
  it('without lines says there was no activity', async () => {
    service.statement.and.returnValue(of(withLines([])));
    await open();
    expect(has('Sin movimientos en este período')).toBeTrue();
  });

  it('the last statement shows its chip, the outstanding and "Pagar"', async () => {
    await open();
    expect(root().querySelector('app-statement-state-chip')).not.toBeNull();
    expect(has('Saldo a pagar $ 11.500,00')).toBeTrue();
    expect(root().querySelector('a[href="/cards/pay"]')).not.toBeNull();
  });

  it('another statement has no chip and no "Pagar"', async () => {
    service.loadCard.and.returnValue(of(card({ lastStatement: lastStatement({ number: 3 }) })));
    await open();
    expect(root().querySelector('app-statement-state-chip')).toBeNull();
    expect(root().querySelector('a[href="/cards/pay"]')).toBeNull();
  });

  it('the last statement already paid has no "Pagar"', async () => {
    service.loadCard.and.returnValue(of(card({ lastStatement: lastStatement({ number: 2, outstanding: '0.00' }) })));
    await open();
    expect(root().querySelector('a[href="/cards/pay"]')).toBeNull();
  });

  // AC-017-11
  it('404 STATEMENT_NOT_FOUND shows a message and a link to the statements', async () => {
    service.statement.and.returnValue(throwError(() => problem(404, 'STATEMENT_NOT_FOUND')));
    await open();
    expect(has('No encontramos ese resumen')).toBeTrue();
    expect(root().querySelector('a[href="/cards?tab=statements"]')).not.toBeNull();
  });

  // AC-017-11
  it('other errors show an error state with "Reintentar"', async () => {
    service.statement.and.returnValue(throwError(() => problem(500, 'INTERNAL_ERROR')));
    await open();
    expect(root().querySelector('app-error-state')).not.toBeNull();
    service.statement.and.returnValue(of(withLines(LINES)));
    Array.from(root().querySelectorAll('button')).find((b) => b.textContent?.includes('Reintentar'))!.click();
    harness.detectChanges();
    expect(root().querySelectorAll('.hb-line').length).toBe(4);
  });
});
