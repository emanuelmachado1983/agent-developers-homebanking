import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { ComponentFixture, TestBed, fakeAsync, flush, tick } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { Subject, finalize, of, throwError } from 'rxjs';
import {
  AccountResponse,
  CreateFixedDepositResponse,
  FixedDepositQuoteResponse,
  FixedDepositRatesResponse
} from '../../../../core/api/models';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { FixedDepositsService } from '../../services/fixed-deposits.service';
import { NewFixedDepositComponent, QUOTE_DEBOUNCE_MS } from './new-fixed-deposit.component';

const ARS_ACCOUNT: AccountResponse = {
  accountNumber: '0000000001',
  type: 'CAJA_AHORRO',
  currency: 'ARS',
  balance: '500000.00',
  status: 'ACTIVE',
  openedAt: '2026-01-01T00:00:00Z'
};

const USD_ACCOUNT: AccountResponse = {
  accountNumber: '0000000002',
  type: 'CUENTA_CORRIENTE',
  currency: 'USD',
  balance: '1000.00',
  status: 'ACTIVE',
  openedAt: '2026-01-01T00:00:00Z'
};

const RATES: FixedDepositRatesResponse = {
  terms: [30, 60, 90, 180, 365],
  rates: [
    { currency: 'ARS', termDays: 30, annualRate: '29.00' },
    { currency: 'ARS', termDays: 60, annualRate: '30.00' },
    { currency: 'ARS', termDays: 90, annualRate: '31.00' },
    { currency: 'ARS', termDays: 180, annualRate: '32.00' },
    { currency: 'ARS', termDays: 365, annualRate: '33.00' },
    { currency: 'USD', termDays: 30, annualRate: '0.50' },
    { currency: 'USD', termDays: 60, annualRate: '0.75' },
    { currency: 'USD', termDays: 90, annualRate: '1.00' },
    { currency: 'USD', termDays: 180, annualRate: '1.25' },
    { currency: 'USD', termDays: 365, annualRate: '1.50' }
  ],
  limits: [
    { currency: 'ARS', minimumAmount: '1000.00', maximumAmount: '1000000.00' },
    { currency: 'USD', minimumAmount: '100.00', maximumAmount: '1000000.00' }
  ]
};

function quoteFor(amount: string, termDays = 30): FixedDepositQuoteResponse {
  return {
    currency: 'ARS',
    amount,
    termDays,
    annualRate: '29.00',
    interest: '2383.56',
    payoutAmount: '102383.56',
    estimatedMaturesAt: '2027-01-12T14:03:22Z'
  };
}

function problem(status: number, errorCode: string, errors?: { field: string; message: string }[]): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: { errorCode, status, title: '', type: '', detail: '', errors } });
}

describe('NewFixedDepositComponent', () => {
  let fixture: ComponentFixture<NewFixedDepositComponent>;
  let component: NewFixedDepositComponent;
  let service: { rates: jasmine.Spy; quote: jasmine.Spy; create: jasmine.Spy };
  let accounts: { list: jasmine.Spy };
  let queryAccount: string | null;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return (root().textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' ');
  }

  function buttonByText(label: string): HTMLButtonElement | undefined {
    return Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').replace(/\u00A0/g, ' ').includes(label));
  }

  function create(): void {
    fixture = TestBed.createComponent(NewFixedDepositComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  function fill(account: string | null, amount: string, term: number | null): void {
    component.form.patchValue({ accountNumber: account ?? '', amount, termDays: term });
    fixture.detectChanges();
  }

  /** Fills the form, waits for the debounce and answers the quote. */
  function fillAndQuote(amount = '100000,00', term = 30): void {
    fill('0000000001', amount, term);
    tick(QUOTE_DEBOUNCE_MS);
    fixture.detectChanges();
  }

  beforeEach(() => {
    queryAccount = null;
    service = {
      rates: jasmine.createSpy('rates').and.returnValue(of(RATES)),
      quote: jasmine.createSpy('quote').and.callFake((_c: string, amount: string, term: number) => of(quoteFor(amount, term))),
      create: jasmine.createSpy('create').and.returnValue(
        of(new HttpResponse<CreateFixedDepositResponse>({ status: 202, body: { id: 'fd-9', status: 'PENDING' } }))
      )
    };
    accounts = { list: jasmine.createSpy('list').and.returnValue(of([ARS_ACCOUNT, USD_ACCOUNT])) };

    TestBed.configureTestingModule({
      imports: [NewFixedDepositComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: FixedDepositsService, useValue: service },
        { provide: AccountsService, useValue: accounts },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { get queryParamMap() { return convertToParamMap(queryAccount ? { account: queryAccount } : {}); } } }
        }
      ]
    });
  });

  // AC-011-02
  it('offers one term per API rate of the selected account currency, with days and rate (nothing hard-coded)', () => {
    create();

    fill('0000000001', '', null);
    expect(component.termOptions().map((r) => [r.termDays, r.annualRate])).toEqual([
      [30, '29.00'], [60, '30.00'], [90, '31.00'], [180, '32.00'], [365, '33.00']
    ]);

    root().querySelector<HTMLElement>('mat-select[formcontrolname="termDays"] .mat-mdc-select-trigger')!.click();
    fixture.detectChanges();
    const options = Array.from(document.querySelectorAll('mat-option')).map((o) => (o.textContent ?? '').replace(/ /g, ' ').trim());
    expect(options[0]).toBe('30 días · TNA 29,00 %');
    expect(options.length).toBe(5);

    fill('0000000002', '', null);
    expect(component.termOptions().map((r) => r.annualRate)).toEqual(['0.50', '0.75', '1.00', '1.25', '1.50']);
  });

  // AC-011-02
  it('shows the minimum and maximum of the selected account currency (from /rates)', () => {
    create();
    fill('0000000001', '', null);
    expect(text()).toContain('Mínimo $ 1.000,00 · Máximo $ 1.000.000,00');

    fill('0000000002', '', null);
    expect(text()).toContain('Mínimo US$ 100,00 · Máximo US$ 1.000.000,00');
  });

  it('preselects the account of ?account= only when it is one of the user\'s accounts', () => {
    queryAccount = '0000000002';
    create();
    expect(component.form.controls.accountNumber.value).toBe('0000000002');
  });

  it('announces an amount above the balance politely (role=status), not as an alert', () => {
    create();
    fill('0000000001', '600000,00', 30);
    const warning = root().querySelector('.hb-warning');
    expect(warning).not.toBeNull();
    expect(warning?.getAttribute('role')).toBe('status');
    expect(warning?.getAttribute('aria-live')).toBe('polite');

    fill('0000000001', '100,00', 30);
    expect(root().querySelector('.hb-warning')).toBeNull();
  });

  it('ignores an ?account= that is not one of the user\'s accounts', () => {
    queryAccount = '9999999999';
    create();
    expect(component.form.controls.accountNumber.value).toBe('');
  });

  // AC-011-03
  it('requests the quote ~400 ms after the last change, once, with the normalized amount', fakeAsync(() => {
    create();

    fill('0000000001', '100000,00', 30);
    tick(QUOTE_DEBOUNCE_MS - 1);
    expect(service.quote).not.toHaveBeenCalled();
    fill('0000000001', '100000,50', 30);
    tick(QUOTE_DEBOUNCE_MS - 1);
    expect(service.quote).not.toHaveBeenCalled();
    tick(1);

    expect(service.quote).toHaveBeenCalledTimes(1);
    expect(service.quote).toHaveBeenCalledWith('ARS', '100000.50', 30);
    flush();
  }));

  // AC-011-03
  it('shows a skeleton while loading and then the API figures (no arithmetic in the frontend)', fakeAsync(() => {
    const answer = new Subject<FixedDepositQuoteResponse>();
    service.quote.and.returnValue(answer);
    create();

    fill('0000000001', '100000,00', 30);
    expect(root().querySelector('.hb-quote-skeleton')).not.toBeNull();
    tick(QUOTE_DEBOUNCE_MS);
    expect(root().querySelector('.hb-quote-skeleton')).not.toBeNull();

    answer.next(quoteFor('100000.00'));
    fixture.detectChanges();

    expect(root().querySelector('.hb-quote-skeleton')).toBeNull();
    const card = (root().querySelector('.hb-quote-card')!.textContent ?? '').replace(/ /g, ' ');
    expect(card).toContain('29,00 %');
    expect(card).toContain('$ 2.383,56');
    expect(card).toContain('$ 102.383,56');
    expect(card).toContain('12/01/2027');
    flush();
  }));

  // AC-011-03
  it('cancels the request in flight when the inputs change, and shows only the last answer', fakeAsync(() => {
    const first = new Subject<FixedDepositQuoteResponse>();
    const second = new Subject<FixedDepositQuoteResponse>();
    let firstUnsubscribed = false;
    service.quote.and.returnValues(first.pipe(finalize(() => (firstUnsubscribed = true))), second);
    create();

    fillAndQuote('100000,00', 30);
    expect(service.quote).toHaveBeenCalledTimes(1);

    fill('0000000001', '200000,00', 60);
    tick(QUOTE_DEBOUNCE_MS);
    expect(service.quote).toHaveBeenCalledTimes(2);
    expect(firstUnsubscribed).toBeTrue();

    first.next({ ...quoteFor('100000.00', 30), interest: '1.11', payoutAmount: '100001.11' });
    second.next({ ...quoteFor('200000.00', 60), interest: '4916.44', payoutAmount: '204916.44' });
    fixture.detectChanges();

    const card = (root().querySelector('.hb-quote-card')!.textContent ?? '').replace(/ /g, ' ');
    expect(card).toContain('$ 204.916,44');
    expect(card).not.toContain('100.001,11');
    flush();
  }));

  // AC-011-03
  it('does not request a quote while the form is invalid and drops the quote in flight', fakeAsync(() => {
    const answer = new Subject<FixedDepositQuoteResponse>();
    let unsubscribed = false;
    service.quote.and.returnValue(answer.pipe(finalize(() => (unsubscribed = true))));
    create();

    fillAndQuote('100000,00', 30);
    fill('0000000001', 'abc', 30);
    tick(QUOTE_DEBOUNCE_MS);

    expect(unsubscribed).toBeTrue();
    expect(service.quote).toHaveBeenCalledTimes(1);
    expect(text()).toContain('Ingresá la cuenta, el monto y el plazo');
    flush();
  }));

  // AC-011-03
  it('"Continuar" is disabled until there is a quote for exactly the inputs on screen', fakeAsync(() => {
    const answer = new Subject<FixedDepositQuoteResponse>();
    service.quote.and.returnValue(answer);
    create();
    expect(buttonByText('Continuar')!.disabled).toBeTrue();

    fill('0000000001', '100000,00', 30);
    tick(QUOTE_DEBOUNCE_MS);
    expect(buttonByText('Continuar')!.disabled).toBeTrue(); // valid form, quote not answered yet

    answer.next(quoteFor('100000.00'));
    fixture.detectChanges();
    expect(buttonByText('Continuar')!.disabled).toBeFalse();

    fill('0000000001', '100001,00', 30); // an edit invalidates the quote at once
    expect(buttonByText('Continuar')!.disabled).toBeTrue();
    flush();
  }));

  // AC-011-03
  it('shows AMOUNT_BELOW_MINIMUM next to the amount and keeps "Continuar" disabled', fakeAsync(() => {
    service.quote.and.returnValue(throwError(() => problem(422, 'AMOUNT_BELOW_MINIMUM')));
    create();

    fillAndQuote('10,00', 30);

    const amountField = root().querySelector('mat-form-field:has(input[formcontrolname="amount"])')!;
    expect((amountField.querySelector('mat-error')?.textContent ?? '').trim()).toBe('El monto es menor al mínimo para esta moneda.');
    expect(root().querySelector('mat-form-field:has(mat-select[formcontrolname="termDays"]) mat-error')).toBeNull();
    expect(buttonByText('Continuar')!.disabled).toBeTrue();
    flush();
  }));

  // AC-011-03
  it('shows PAYOUT_ABOVE_MAXIMUM next to the amount and TERM_NOT_OFFERED next to the term', fakeAsync(() => {
    service.quote.and.returnValue(throwError(() => problem(422, 'PAYOUT_ABOVE_MAXIMUM')));
    create();
    fillAndQuote('1000000,00', 30);
    const amountField = root().querySelector('mat-form-field:has(input[formcontrolname="amount"])')!;
    expect((amountField.querySelector('mat-error')?.textContent ?? '')).toContain('supera el máximo permitido');

    service.quote.and.returnValue(throwError(() => problem(422, 'TERM_NOT_OFFERED')));
    fillAndQuote('100000,00', 60);
    const termField = root().querySelector('mat-form-field:has(mat-select[formcontrolname="termDays"])')!;
    expect((termField.querySelector('mat-error')?.textContent ?? '')).toContain('Ese plazo no está disponible');
    expect(amountField.querySelector('mat-error')).toBeNull();
    flush();
  }));

  it('a quote error that is not about a field shows a message with retry in the card', fakeAsync(() => {
    service.quote.and.returnValue(throwError(() => problem(503, 'SERVICE_UNAVAILABLE')));
    create();
    fillAndQuote();

    const card = (root().querySelector('.hb-quote-card')!.textContent ?? '').replace(/ /g, ' ');
    expect(card).toContain('No pudimos calcular la simulación.');
    expect(card).toContain('Reintentar');

    service.quote.and.callFake((_c: string, amount: string, term: number) => of(quoteFor(amount, term)));
    root().querySelector<HTMLButtonElement>('.hb-quote-card button')!.click();
    tick(QUOTE_DEBOUNCE_MS);
    fixture.detectChanges();
    expect(buttonByText('Continuar')!.disabled).toBeFalse();
    flush();
  }));

  // AC-011-06
  it('shows the non-cancellable notice on the form and on the confirmation', fakeAsync(() => {
    create();
    const notice = 'no se puede cancelar antes de su vencimiento';
    expect(text()).toContain(notice);

    fillAndQuote();
    buttonByText('Continuar')!.click();
    fixture.detectChanges();

    expect(component.step()).toBe('confirm');
    expect(text()).toContain(notice);
    flush();
  }));

  // AC-011-04
  it('the confirmation summarizes the API quote and sends nothing until "Confirmar"', fakeAsync(() => {
    create();
    fillAndQuote();
    buttonByText('Continuar')!.click();
    fixture.detectChanges();

    const summary = text();
    expect(summary).toContain('Caja de ahorro · ARS · 0000 000 001');
    expect(summary).toContain('$ 100.000,00');
    expect(summary).toContain('30 días · TNA 29,00 %');
    expect(summary).toContain('$ 2.383,56');
    expect(summary).toContain('$ 102.383,56');
    expect(summary).toContain('12/01/2027');
    expect(buttonByText('Confirmar $ 100.000,00')).toBeDefined();
    expect(service.create).not.toHaveBeenCalled();
    flush();
  }));

  // AC-011-04
  it('"Volver" goes back to the form keeping the values', fakeAsync(() => {
    create();
    fillAndQuote('150000,50', 90);
    buttonByText('Continuar')!.click();
    fixture.detectChanges();

    buttonByText('Volver')!.click();
    fixture.detectChanges();

    expect(component.step()).toBe('form');
    expect(component.form.getRawValue()).toEqual({ accountNumber: '0000000001', amount: '150000,50', termDays: 90 });
    expect(root().querySelector<HTMLInputElement>('input[formcontrolname="amount"]')!.value).toBe('150000,50');
    expect(buttonByText('Continuar')!.disabled).toBeFalse();
    expect(service.create).not.toHaveBeenCalled();
    flush();
  }));

  // AC-011-04
  it('"Confirmar" posts once (the button is disabled in flight) and a 202 opens the detail', fakeAsync(() => {
    const post = new Subject<HttpResponse<CreateFixedDepositResponse>>();
    service.create.and.returnValue(post);
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
    create();
    fillAndQuote();
    buttonByText('Continuar')!.click();
    fixture.detectChanges();

    const confirm = buttonByText('Confirmar $ 100.000,00')!;
    confirm.click();
    fixture.detectChanges();
    expect(confirm.disabled).toBeTrue();
    expect(root().querySelector('.hb-step-actions mat-spinner')).not.toBeNull();
    confirm.click();
    component.confirm();

    expect(service.create).toHaveBeenCalledTimes(1);
    expect(service.create).toHaveBeenCalledWith({ accountNumber: '0000000001', amount: '100000.00', termDays: 30 });

    post.next(new HttpResponse({ status: 202, body: { id: 'fd-9', status: 'PENDING' } }));
    post.complete();
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledWith(['/fixed-deposits', 'fd-9']);
    component.confirm();
    expect(service.create).toHaveBeenCalledTimes(1);
    flush();
  }));

  // AC-011-04
  it('a rejected POST (422) goes back to the form with the error next to its field and no re-submit', fakeAsync(() => {
    service.create.and.returnValue(throwError(() => problem(422, 'AMOUNT_BELOW_MINIMUM')));
    create();
    fillAndQuote();
    buttonByText('Continuar')!.click();
    fixture.detectChanges();

    buttonByText('Confirmar $ 100.000,00')!.click();
    fixture.detectChanges();
    tick();
    fixture.detectChanges();
    fixture.detectChanges(); // the form field computes its error state while the new step renders

    expect(component.step()).toBe('form');
    const amountField = root().querySelector('mat-form-field:has(input[formcontrolname="amount"])')!;
    expect((amountField.querySelector('mat-error')?.textContent ?? '')).toContain('menor al mínimo');
    expect(root().querySelector('.hb-return-reason')).not.toBeNull();
    expect(buttonByText('Continuar')!.disabled).toBeTrue();
    flush();
  }));

  it('a failure that is not about a field stays on the confirmation with the message and lets the user retry', fakeAsync(() => {
    service.create.and.returnValue(throwError(() => problem(500, 'INTERNAL_ERROR')));
    create();
    fillAndQuote();
    buttonByText('Continuar')!.click();
    fixture.detectChanges();

    const confirm = buttonByText('Confirmar $ 100.000,00')!;
    confirm.click();
    fixture.detectChanges();

    expect(component.step()).toBe('confirm');
    expect(text()).toContain('Algo salió mal de nuestro lado');
    expect(confirm.disabled).toBeFalse();
    flush();
  }));

  it('an unknown outcome (network error) warns and points to the list instead of re-posting silently', fakeAsync(() => {
    service.create.and.returnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
    create();
    fillAndQuote();
    buttonByText('Continuar')!.click();
    fixture.detectChanges();

    buttonByText('Confirmar $ 100.000,00')!.click();
    fixture.detectChanges();

    expect(text()).toContain('No pudimos confirmar si el plazo fijo se creó');
    expect(root().querySelector('a[href="/fixed-deposits"]')).not.toBeNull();
    flush();
  }));

  // AC-011-08
  it('shows a skeleton while loading, an error state with retry and an empty state without accounts', () => {
    const accountsAnswer = new Subject<AccountResponse[]>();
    accounts.list.and.returnValue(accountsAnswer);
    create();
    expect(root().querySelector('mat-progress-bar')).not.toBeNull();
    expect(root().querySelector('.hb-skeleton')).not.toBeNull();

    accountsAnswer.error(problem(503, 'SERVICE_UNAVAILABLE'));
    fixture.detectChanges();
    expect(text()).toContain('El servicio no está disponible');
    expect(buttonByText('Reintentar')).toBeDefined();

    accounts.list.and.returnValue(of([]));
    buttonByText('Reintentar')!.click();
    fixture.detectChanges();
    expect(text()).toContain('Necesitás una cuenta para constituir un plazo fijo');
    expect(root().querySelector('a[href="/accounts"]')).not.toBeNull();
  });

  // AC-011-09
  it('the form follows the language: labels, terms and the hint in English', () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [NewFixedDepositComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('en'),
        provideRouter([]),
        { provide: FixedDepositsService, useValue: service },
        { provide: AccountsService, useValue: accounts },
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({ account: '0000000001' }) } } }
      ]
    });
    create();

    const english = text();
    expect(english).toContain('Minimum ARS 1,000.00 · Maximum ARS 1,000,000.00');
    expect(english).toContain("can't be cancelled before it matures");
    expect(english).toContain('Continue');
  });
});
