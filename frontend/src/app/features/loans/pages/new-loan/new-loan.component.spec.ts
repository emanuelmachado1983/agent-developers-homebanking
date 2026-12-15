import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { ComponentFixture, TestBed, fakeAsync, tick } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { Subject, finalize, of, throwError } from 'rxjs';
import { CreateLoanResponse, LoanQuoteResponse, Page, LoanResponse } from '../../../../core/api/models';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { ARS_ACCOUNT, OFFER, USD_ACCOUNT, loan, problem, quoteFor } from '../../../../../testing/loan-fixtures';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { LanguageService } from '../../../../core/i18n/language.service';
import { LoansService } from '../../services/loans.service';
import { NewLoanComponent, QUOTE_DEBOUNCE_MS } from './new-loan.component';

function page(content: LoanResponse[]): Page<LoanResponse> {
  return { content, page: 0, size: 1, totalElements: content.length, totalPages: content.length };
}

describe('NewLoanComponent', () => {
  let fixture: ComponentFixture<NewLoanComponent>;
  let component: NewLoanComponent;
  let service: { offer: jasmine.Spy; quote: jasmine.Spy; create: jasmine.Spy; list: jasmine.Spy };
  let accounts: { list: jasmine.Spy };
  let query: Record<string, string>;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return (root().textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' ');
  }

  function create(): void {
    fixture = TestBed.createComponent(NewLoanComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  function fill(account: string | null, amount: string, term: number | null): void {
    component.form.patchValue({ accountNumber: account ?? '', amount, termMonths: term });
    fixture.detectChanges();
  }

  function fillAndQuote(amount = '10000,00', term = 6): void {
    fill('0000000001', amount, term);
    tick(QUOTE_DEBOUNCE_MS);
    fixture.detectChanges();
  }

  function continueButton(): HTMLButtonElement {
    return root().querySelector<HTMLButtonElement>('button[type="submit"]')!;
  }

  function confirmButton(): HTMLButtonElement {
    return root().querySelectorAll<HTMLButtonElement>('.hb-step-actions button')[1];
  }

  beforeEach(() => {
    query = {};
    service = {
      offer: jasmine.createSpy('offer').and.returnValue(of(OFFER)),
      quote: jasmine.createSpy('quote').and.callFake((amount: string, term: number) => of(quoteFor(amount, term))),
      create: jasmine.createSpy('create').and.returnValue(
        of(new HttpResponse<CreateLoanResponse>({ status: 202, body: { id: 'loan-9', status: 'PENDING' } }))
      ),
      list: jasmine.createSpy('list').and.returnValue(of(page([])))
    };
    accounts = { list: jasmine.createSpy('list').and.returnValue(of([ARS_ACCOUNT, USD_ACCOUNT])) };

    TestBed.configureTestingModule({
      imports: [NewLoanComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: LoansService, useValue: service },
        { provide: AccountsService, useValue: accounts },
        { provide: ActivatedRoute, useValue: { snapshot: { get queryParamMap() { return convertToParamMap(query); } } } }
      ]
    });
  });

  // AC-015-02
  it('offers the terms and rates of the offer (nothing hard-coded)', () => {
    create();

    expect(component.termOptions().map((r) => [r.termMonths, r.annualRate])).toEqual([
      [6, '60.00'], [12, '65.00'], [18, '68.00'], [24, '70.00'], [36, '75.00']
    ]);
    root().querySelector<HTMLElement>('mat-select[formcontrolname="termMonths"] .mat-mdc-select-trigger')!.click();
    fixture.detectChanges();
    const options = Array.from(document.querySelectorAll('mat-option')).map((o) => (o.textContent ?? '').replace(/ /g, ' ').trim());
    expect(options[0]).toBe('6 meses · TNA 60,00 %');
    expect(options.length).toBe(5);
  });

  it('shows the limits of the offer as a hint', () => {
    create();
    expect(text()).toContain('Entre $ 10.000,00 y $ 1.000.000,00');
  });

  // AC-015-03
  it('rejects an amount outside the limits of the offer with the message of the range, without asking for a quote', fakeAsync(() => {
    create();

    fill('0000000001', '9999,99', 6);
    component.form.controls.amount.markAsTouched();
    fixture.detectChanges();
    expect(component.form.controls.amount.errors?.['amountRange']).toBeTrue();
    expect(text()).toContain('El monto debe estar entre $ 10.000,00 y $ 1.000.000,00');

    fill('0000000001', '1000000,01', 6);
    expect(component.form.controls.amount.errors?.['amountRange']).toBeTrue();
    tick(QUOTE_DEBOUNCE_MS);
    expect(service.quote).not.toHaveBeenCalled();
    expect(continueButton().disabled).toBeTrue();

    fill('0000000001', '1000000,00', 6);
    expect(component.form.controls.amount.errors).toBeNull();
    tick(QUOTE_DEBOUNCE_MS);
    expect(service.quote).toHaveBeenCalledOnceWith('1000000.00', 6);
  }));

  // AC-015-04
  it('lists only the ARS accounts', () => {
    create();
    expect(component.arsAccounts().map((a) => a.accountNumber)).toEqual(['0000000001']);

    root().querySelector<HTMLElement>('mat-select[formcontrolname="accountNumber"] .mat-mdc-select-trigger')!.click();
    fixture.detectChanges();
    expect(document.querySelectorAll('mat-option').length).toBe(1);
  });

  // AC-015-04
  it('without an ARS account shows the message and keeps "Continuar" disabled', () => {
    accounts.list.and.returnValue(of([USD_ACCOUNT]));
    create();

    expect(text()).toContain('Necesitás una cuenta en pesos para pedir un préstamo');
    expect(continueButton().disabled).toBeTrue();
  });

  it('preselects account, amount and term from the query params when they are valid', () => {
    query = { account: '0000000001', amount: '25000.50', term: '12' };
    create();

    expect(component.form.controls.accountNumber.value).toBe('0000000001');
    expect(component.form.controls.amount.value).toBe('25000,50');
    expect(component.form.controls.termMonths.value).toBe(12);
  });

  it('ignores a ?account= that is not an ARS account of the user, and an unoffered ?term=', () => {
    query = { account: '0000000002', term: '7', amount: 'abc' };
    create();

    // The only ARS account is preselected when ?account= is not usable.
    expect(component.form.controls.accountNumber.value).toBe('0000000001');
    expect(component.form.controls.termMonths.value).toBeNull();
    expect(component.form.controls.amount.value).toBe('');
  });

  it('preselects the only ARS account and shows its available balance', () => {
    create();

    expect(component.form.controls.accountNumber.value).toBe('0000000001');
    expect(root().querySelector('.hb-available-balance')?.textContent).toContain('Saldo disponible');
    expect(root().querySelector('.hb-available-balance')?.textContent).toContain('500.000,00');
  });

  it('does not preselect when there are two ARS accounts', () => {
    accounts.list.and.returnValue(of([ARS_ACCOUNT, { ...ARS_ACCOUNT, accountNumber: '0000000009' }]));
    create();

    expect(component.form.controls.accountNumber.value).toBe('');
  });

  it('keeps the quote and does not ask again when only the account changes', fakeAsync(() => {
    accounts.list.and.returnValue(of([ARS_ACCOUNT, { ...ARS_ACCOUNT, accountNumber: '0000000009' }]));
    create();
    fillAndQuote();
    expect(service.quote).toHaveBeenCalledTimes(1);
    expect(component.canContinue()).toBeTrue();

    fill('0000000009', '10000,00', 6);
    expect(component.quote().kind).toBe('ok');
    tick(QUOTE_DEBOUNCE_MS);
    expect(service.quote).toHaveBeenCalledTimes(1);
    expect(component.canContinue()).toBeTrue();
  }));

  it('a language switch on the confirmation step keeps the summary and does not ask for a new quote', fakeAsync(() => {
    create();
    fillAndQuote();
    continueButton().click();
    fixture.detectChanges();

    TestBed.inject(LanguageService).set('en');
    tick(QUOTE_DEBOUNCE_MS);
    fixture.detectChanges();

    expect(component.step()).toBe('confirm');
    expect(service.quote).toHaveBeenCalledTimes(1);
    expect(component.matchingQuote()).not.toBeNull();
    expect(confirmButton().disabled).toBeFalse();
    expect(root().querySelector('.hb-confirmation-list')).not.toBeNull();
    expect(service.create).not.toHaveBeenCalled();
  }));

  // AC-015-02
  it('requests the quote ~400 ms after the last change, once, with the normalized amount', fakeAsync(() => {
    create();

    fill('0000000001', '10000,00', 6);
    tick(QUOTE_DEBOUNCE_MS - 1);
    expect(service.quote).not.toHaveBeenCalled();
    fill('0000000001', '10000,50', 6);
    tick(QUOTE_DEBOUNCE_MS - 1);
    expect(service.quote).not.toHaveBeenCalled();
    tick(1);

    expect(service.quote).toHaveBeenCalledOnceWith('10000.50', 6);
  }));

  it('does not request a quote for an invalid amount or a missing term', fakeAsync(() => {
    create();
    fill('0000000001', 'abc', 6);
    tick(QUOTE_DEBOUNCE_MS);
    fill('0000000001', '10000,00', null);
    tick(QUOTE_DEBOUNCE_MS);
    fill('0000000001', '0,00', 6);
    tick(QUOTE_DEBOUNCE_MS);
    expect(service.quote).not.toHaveBeenCalled();
  }));

  it('cancels the quote in flight when the values change and shows only the last answer', fakeAsync(() => {
    const pending: Subject<LoanQuoteResponse>[] = [];
    let unsubscribed = 0;
    service.quote.and.callFake(() => {
      const subject = new Subject<LoanQuoteResponse>();
      pending.push(subject);
      return subject.pipe(finalize(() => unsubscribed++));
    });
    create();

    fill('0000000001', '10000,00', 6);
    tick(QUOTE_DEBOUNCE_MS);
    fill('0000000001', '20000,00', 6);
    expect(unsubscribed).toBe(1);
    tick(QUOTE_DEBOUNCE_MS);
    pending[0].next(quoteFor('10000.00'));
    pending[1].next(quoteFor('20000.00'));
    fixture.detectChanges();

    expect(component.matchingQuote()?.amount).toBe('20000.00');
  }));

  // AC-015-02
  it('shows the figures of the quote as the API sent them, with the schedule collapsed until asked', fakeAsync(() => {
    create();
    fillAndQuote();

    expect(text()).toContain('Cuota mensual');
    expect(text()).toContain('$ 1.850,50');
    expect(text()).toContain('60,00 %');
    expect(text()).toContain('$ 1.103,00');
    expect(text()).toContain('$ 11.103,00');
    expect(text()).toContain('La última cuota puede diferir en unos centavos.');
    expect(root().querySelector('app-loan-schedule')).toBeNull();
    expect(root().querySelector('mat-card[aria-live="polite"]')).not.toBeNull();

    const toggle = Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes('Ver cronograma'))!;
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    toggle.click();
    fixture.detectChanges();
    expect(root().querySelectorAll('app-loan-schedule tbody tr').length).toBe(6);
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
  }));

  // AC-015-03
  it('maps a 422 of the quote to the field: TERM_NOT_OFFERED on the term, AMOUNT_ABOVE_MAXIMUM on the amount', fakeAsync(() => {
    service.quote.and.returnValues(throwError(() => problem(422, 'TERM_NOT_OFFERED')), throwError(() => problem(422, 'AMOUNT_ABOVE_MAXIMUM')));
    create();

    fillAndQuote('10000,00', 6);
    expect(component.serverError('termMonths')).toBe('errors.TERM_NOT_OFFERED');
    expect(text()).toContain('Ese plazo no está disponible');
    expect(continueButton().disabled).toBeTrue();

    fillAndQuote('10000,00', 12);
    expect(component.serverError('amount')).toBe('errors.AMOUNT_ABOVE_MAXIMUM');
    expect(text()).toContain('El monto supera el máximo permitido.');
  }));

  it('shows another quote error inline with a retry button that asks again', fakeAsync(() => {
    service.quote.and.returnValues(throwError(() => problem(500, 'INTERNAL_ERROR')), of(quoteFor('10000.00')));
    create();
    fillAndQuote();

    expect(text()).toContain('No pudimos calcular la simulación.');
    const retry = Array.from(root().querySelectorAll('mat-card button')).find((b) => (b.textContent ?? '').includes('Reintentar'))! as HTMLButtonElement;
    retry.click();
    tick(QUOTE_DEBOUNCE_MS);
    fixture.detectChanges();

    expect(service.quote).toHaveBeenCalledTimes(2);
    expect(component.matchingQuote()).not.toBeNull();
  }));

  // AC-015-05
  it('keeps "Continuar" disabled until there is a quote for the current values', fakeAsync(() => {
    create();
    expect(continueButton().disabled).toBeTrue();

    fill('0000000001', '10000,00', 6);
    expect(continueButton().disabled).toBeTrue();
    tick(QUOTE_DEBOUNCE_MS);
    fixture.detectChanges();
    expect(continueButton().disabled).toBeFalse();

    fill('0000000001', '12000,00', 6);
    expect(continueButton().disabled).toBeTrue();
    tick(QUOTE_DEBOUNCE_MS);
    fixture.detectChanges();
    expect(continueButton().disabled).toBeFalse();
  }));

  // AC-015-05
  it('does not send the POST until "Confirmar"; the confirmation shows the summary from the quote', fakeAsync(() => {
    create();
    fillAndQuote();

    continueButton().click();
    fixture.detectChanges();

    expect(service.create).not.toHaveBeenCalled();
    const summary = text();
    for (const expected of ['$ 10.000,00', '6 meses · TNA 60,00 %', '$ 1.850,50', '$ 1.103,00', '$ 11.103,00', 'Caja de ahorro', '0000 000 001',
      'Las cuotas se debitan automáticamente de esta cuenta cada 30 días desde la acreditación. Si no hay saldo, la cuota queda vencida y la reintentamos todos los días, sin recargos.']) {
      expect(summary).withContext(expected).toContain(expected);
    }

    const back = Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes('Volver'))!;
    back.click();
    fixture.detectChanges();
    expect(component.step()).toBe('form');
    expect(component.form.controls.amount.value).toBe('10000,00');
  }));

  // AC-015-05
  it('Confirmar sends one POST with the amount and term of the quote and opens the detail on 202', fakeAsync(() => {
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
    create();
    fillAndQuote('10000,00', 12);
    continueButton().click();
    fixture.detectChanges();

    confirmButton().click();
    fixture.detectChanges();

    expect(service.create).toHaveBeenCalledOnceWith({ accountNumber: '0000000001', amount: '10000.00', termMonths: 12 });
    expect(navigate).toHaveBeenCalledWith(['/loans', 'loan-9']);
  }));

  // AC-015-05
  it('does not send a second POST while the first is in flight or after it was accepted', fakeAsync(() => {
    const inFlight = new Subject<HttpResponse<CreateLoanResponse>>();
    service.create.and.returnValue(inFlight);
    spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
    create();
    fillAndQuote();
    continueButton().click();
    fixture.detectChanges();

    component.confirm();
    component.confirm();
    fixture.detectChanges();
    expect(service.create).toHaveBeenCalledTimes(1);
    expect(confirmButton().disabled).toBeTrue();

    inFlight.next(new HttpResponse({ status: 202, body: { id: 'loan-9', status: 'PENDING' } }));
    component.confirm();
    expect(service.create).toHaveBeenCalledTimes(1);
  }));

  // AC-015-03
  const FIELD_CASES: [string, number, string, 'accountNumber' | 'amount' | 'termMonths'][] = [
    ['ACCOUNT_NOT_FOUND', 404, 'errors.ACCOUNT_NOT_FOUND', 'accountNumber'],
    ['CURRENCY_NOT_SUPPORTED', 422, 'errors.CURRENCY_NOT_SUPPORTED', 'accountNumber'],
    ['TERM_NOT_OFFERED', 422, 'errors.TERM_NOT_OFFERED', 'termMonths'],
    ['AMOUNT_BELOW_MINIMUM', 422, 'errors.AMOUNT_BELOW_MINIMUM', 'amount'],
    ['AMOUNT_ABOVE_MAXIMUM', 422, 'errors.AMOUNT_ABOVE_MAXIMUM', 'amount']
  ];
  for (const [code, status, key, field] of FIELD_CASES) {
    it(`POST ${code} goes back to the form with the message next to the ${field} field`, fakeAsync(() => {
      service.create.and.returnValue(throwError(() => problem(status, code)));
      create();
      fillAndQuote();
      continueButton().click();
      fixture.detectChanges();

      confirmButton().click();
      fixture.detectChanges();

      expect(component.step()).toBe('form');
      expect(component.serverError(field)).toBe(key);
      expect(root().querySelector('mat-error')).not.toBeNull();
      expect(root().querySelector('[role="alert"]')).not.toBeNull();
      expect(continueButton().disabled).toBeTrue();
    }));
  }

  it('POST VALIDATION_ERROR maps each reported field to its own message', fakeAsync(() => {
    service.create.and.returnValue(
      throwError(() => problem(400, 'VALIDATION_ERROR', [{ field: 'amount', message: 'x' }, { field: 'termMonths', message: 'y' }]))
    );
    create();
    fillAndQuote();
    continueButton().click();
    fixture.detectChanges();
    confirmButton().click();
    fixture.detectChanges();

    expect(component.serverError('amount')).toBe('errors.field.amount');
    expect(component.serverError('termMonths')).toBe('errors.field.termMonths');
  }));

  it('POST error that belongs to no field stays on the confirmation with the message', fakeAsync(() => {
    service.create.and.returnValue(throwError(() => problem(500, 'INTERNAL_ERROR')));
    create();
    fillAndQuote();
    continueButton().click();
    fixture.detectChanges();
    confirmButton().click();
    fixture.detectChanges();

    expect(component.step()).toBe('confirm');
    expect(root().querySelector('[role="alert"]')?.textContent).toContain('Algo salió mal');
    expect(confirmButton().disabled).toBeFalse();
  }));

  it('an ambiguous failure (network down) points to the list instead of retrying blindly', fakeAsync(() => {
    service.create.and.returnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
    create();
    fillAndQuote();
    continueButton().click();
    fixture.detectChanges();
    confirmButton().click();
    fixture.detectChanges();

    expect(component.ambiguousSubmit()).toBeTrue();
    expect(root().querySelector('a[href="/loans"]')).not.toBeNull();
  }));

  // AC-015-05, D-015-04
  it('on load, an active newest loan replaces the form with the message and a link to it', () => {
    service.list.and.returnValue(of(page([loan('ACTIVE', { id: 'loan-7' })])));
    create();

    expect(service.list).toHaveBeenCalledWith(0, 1);
    expect(root().querySelector('form')).toBeNull();
    expect(text()).toContain('Ya tenés un préstamo en curso');
    const link = root().querySelector<HTMLAnchorElement>('a[href="/loans/loan-7"]');
    expect(link?.textContent).toContain('Ver préstamo');
  });

  it('PENDING and REQUIRES_ATTENTION also block; PAID_OFF and FAILED do not', () => {
    for (const [status, blocked] of [['PENDING', true], ['REQUIRES_ATTENTION', true], ['PAID_OFF', false], ['FAILED', false]] as const) {
      TestBed.resetTestingModule();
      query = {};
      TestBed.configureTestingModule({
        imports: [NewLoanComponent, NoopAnimationsModule],
        providers: [
          provideI18nTesting('es'),
          provideRouter([]),
          { provide: LoansService, useValue: { ...service, list: () => of(page([loan(status)])) } },
          { provide: AccountsService, useValue: accounts },
          { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({}) } } }
        ]
      });
      create();
      expect(component.loadState()).withContext(status).toBe(blocked ? 'blocked' : 'ready');
    }
  });

  // AC-015-05
  it('a 409 ACTIVE_LOAN_EXISTS from the POST shows the same block with a link to the active loan', fakeAsync(() => {
    service.create.and.returnValue(throwError(() => problem(409, 'ACTIVE_LOAN_EXISTS')));
    create();
    fillAndQuote();
    continueButton().click();
    fixture.detectChanges();
    service.list.and.returnValue(of(page([loan('PENDING', { id: 'loan-8' })])));

    confirmButton().click();
    fixture.detectChanges();

    expect(root().querySelector('form')).toBeNull();
    expect(text()).toContain('Ya tenés un préstamo en curso');
    expect(root().querySelector('a[href="/loans/loan-8"]')).not.toBeNull();
  }));

  // AC-015-08
  it('shows an error state with "Reintentar" when the offer cannot be loaded, and loads again', () => {
    service.offer.and.returnValues(throwError(() => problem(503, 'SERVICE_UNAVAILABLE')), of(OFFER));
    create();

    expect(component.loadState()).toBe('error');
    const retry = Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes('Reintentar'))!;
    retry.click();
    fixture.detectChanges();
    expect(component.loadState()).toBe('ready');
  });

  // AC-015-09
  it('shows the texts in English with the format of that language', () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [NewLoanComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('en'),
        provideRouter([]),
        { provide: LoansService, useValue: service },
        { provide: AccountsService, useValue: accounts },
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({}) } } }
      ]
    });
    create();

    expect(text()).toContain('Between ARS 10,000.00 and ARS 1,000,000.00');
    expect(text()).toContain('The money goes here and the installments are debited from here');
  });
});
