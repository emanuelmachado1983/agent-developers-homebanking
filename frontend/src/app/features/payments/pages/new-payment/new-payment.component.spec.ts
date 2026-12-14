import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { AccountResponse, Biller, CreatePaymentResponse } from '../../../../core/api/models';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { PaymentsService } from '../../services/payments.service';
import { NewPaymentComponent } from './new-payment.component';

const ARS_ACCOUNT: AccountResponse = {
  accountNumber: '0000000001',
  type: 'CAJA_AHORRO',
  currency: 'ARS',
  balance: '500000.00',
  status: 'ACTIVE',
  openedAt: '2026-01-01T00:00:00Z'
};

const USD_ACCOUNT: AccountResponse = { ...ARS_ACCOUNT, accountNumber: '0000000002', type: 'CUENTA_CORRIENTE', currency: 'USD', balance: '1000.00' };

const BILLERS: Biller[] = [
  { id: 'atlas-insurance', name: 'Atlas Insurance', category: 'INSURANCE', currency: 'USD', referencePattern: 'POL-\\d{7}' },
  { id: 'northern-electric', name: 'Northern Electric', category: 'ELECTRICITY', currency: 'ARS', referencePattern: '\\d{8,12}' },
  { id: 'river-water', name: 'River Water Co.', category: 'WATER', currency: 'ARS', referencePattern: '\\d{6,10}' },
  { id: 'mystery', name: 'Mystery Corp', category: 'SPACE', currency: 'ARS', referencePattern: '.*' }
];

function problem(status: number, errorCode: string, errors?: { field: string; message: string }[]): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: { errorCode, status, title: '', type: '', detail: '', errors } });
}

describe('NewPaymentComponent', () => {
  let fixture: ComponentFixture<NewPaymentComponent>;
  let component: NewPaymentComponent;
  let payments: { billers: jasmine.Spy; create: jasmine.Spy };
  let accounts: AccountResponse[];
  let query: Record<string, string>;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return (root().textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' ');
  }

  function create(): void {
    fixture = TestBed.createComponent(NewPaymentComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  function setValues(values: Partial<{ billerId: string; accountNumber: string; customerReference: string; amount: string }>): void {
    component.form.patchValue(values);
    fixture.detectChanges();
  }

  function fillValid(): void {
    setValues({ billerId: 'northern-electric', accountNumber: '0000000001', customerReference: '00123456', amount: '15000,00' });
  }

  function continueButton(): HTMLButtonElement {
    return Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes('Continuar')) as HTMLButtonElement;
  }

  function confirmButton(): HTMLButtonElement {
    return Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes('Pagar')) as HTMLButtonElement;
  }

  function goToConfirmation(): void {
    fillValid();
    component.goToConfirmation();
    fixture.detectChanges();
  }

  beforeEach(() => {
    accounts = [ARS_ACCOUNT, USD_ACCOUNT];
    query = {};
    payments = {
      billers: jasmine.createSpy('billers').and.callFake(() => of(BILLERS)),
      create: jasmine.createSpy('create').and.returnValue(of(new HttpResponse<CreatePaymentResponse>({ status: 202, body: { id: 'p-1', status: 'PENDING' } })))
    };
    TestBed.configureTestingModule({
      imports: [NewPaymentComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: PaymentsService, useValue: payments },
        { provide: AccountsService, useValue: { list: () => of(accounts) } },
        { provide: ActivatedRoute, useValue: { snapshot: { get queryParamMap() { return convertToParamMap(query); } } } }
      ]
    });
  });

  // AC-013-07
  it('shows a loading state while accounts and billers load', () => {
    payments.billers.and.returnValue(new Subject());
    create();

    expect(root().querySelector('mat-progress-bar')).not.toBeNull();
    expect(root().querySelector('.hb-skeleton')).not.toBeNull();
  });

  // AC-013-07
  it('shows an error state with retry when the catalog cannot be loaded', () => {
    payments.billers.and.returnValue(throwError(() => problem(503, 'SERVICE_UNAVAILABLE')));
    create();

    expect(root().querySelector('app-error-state')).not.toBeNull();
    payments.billers.and.returnValue(of(BILLERS));
    (root().querySelector('app-error-state button') as HTMLButtonElement).click();
    fixture.detectChanges();

    expect(root().querySelector('form')).not.toBeNull();
  });

  it('without accounts shows the empty state with a link to the accounts', () => {
    accounts = [];
    create();

    expect(text()).toContain('Necesitás una cuenta para pagar un servicio');
    expect(root().querySelector('app-empty-state a')?.getAttribute('href')).toBe('/accounts');
  });

  // AC-013-02
  it('groups the billers by translated category, with name and currency, and unknown categories under "Otro"', () => {
    create();

    const groups = component.billerGroups();
    expect(groups.map((g) => g.category)).toEqual(['ELECTRICITY', 'WATER', 'INSURANCE', 'OTHER']);
    expect(groups[3].billers.map((b) => b.name)).toEqual(['Mystery Corp']);

    (root().querySelector('mat-select[formControlName="billerId"]') as HTMLElement).click();
    fixture.detectChanges();
    const labels = Array.from(document.querySelectorAll('mat-optgroup .mat-mdc-optgroup-label')).map((e) => (e.textContent ?? '').trim());
    expect(labels).toEqual(['Electricidad', 'Agua', 'Seguros', 'Otro']);
    const options = Array.from(document.querySelectorAll('mat-option')).map((e) => (e.textContent ?? '').trim());
    expect(options).toContain('Northern Electric · ARS');
    expect(options).toContain('Atlas Insurance · USD');
  });

  // AC-013-02
  it('offers only the accounts in the currency of the chosen biller', () => {
    create();
    expect(component.eligibleAccounts().length).toBe(2);

    setValues({ billerId: 'northern-electric' });
    expect(component.eligibleAccounts().map((a) => a.accountNumber)).toEqual(['0000000001']);

    setValues({ billerId: 'atlas-insurance' });
    expect(component.eligibleAccounts().map((a) => a.accountNumber)).toEqual(['0000000002']);
  });

  // AC-013-02
  it('clears the account when a biller of another currency is chosen, and keeps it when the currency is the same', () => {
    create();
    setValues({ billerId: 'northern-electric', accountNumber: '0000000001' });

    setValues({ billerId: 'river-water' });
    expect(component.form.controls.accountNumber.value).toBe('0000000001');

    setValues({ billerId: 'atlas-insurance' });
    expect(component.form.controls.accountNumber.value).toBe('');
  });

  // AC-013-02
  it('without an account in the biller currency, says so, and "Continuar" stays disabled', () => {
    accounts = [ARS_ACCOUNT];
    create();

    setValues({ billerId: 'atlas-insurance', customerReference: 'POL-1234567', amount: '10,00' });

    expect(component.noAccountForBiller()).toBeTrue();
    expect(text()).toContain('No tenés cuentas en USD para pagar este servicio');
    expect(continueButton().disabled).toBeTrue();
  });

  // AC-013-03
  it('validates the customer reference with the pattern of the biller from the API (whole match, trimmed)', () => {
    create();
    setValues({ billerId: 'northern-electric' });
    const reference = component.form.controls.customerReference;

    setValues({ customerReference: '1234567' });
    expect(reference.errors?.['referencePattern']).toBeTrue();
    setValues({ customerReference: 'x00123456' });
    expect(reference.errors?.['referencePattern']).toBeTrue();
    setValues({ customerReference: '00123456' });
    expect(reference.valid).toBeTrue();
    setValues({ customerReference: '  00123456  ' });
    expect(reference.valid).toBeTrue();

    setValues({ billerId: 'atlas-insurance', customerReference: '00123456' });
    expect(reference.errors?.['referencePattern']).withContext('re-validated against the new biller').toBeTrue();
    setValues({ customerReference: 'POL-1234567' });
    expect(reference.valid).toBeTrue();
  });

  // AC-013-03
  it('requires 1 to 30 characters after trimming', () => {
    create();
    setValues({ billerId: 'mystery' });
    const reference = component.form.controls.customerReference;

    setValues({ customerReference: '    ' });
    expect(reference.errors?.['required']).toBeTrue();
    setValues({ customerReference: 'a'.repeat(30) });
    expect(reference.valid).toBeTrue();
    setValues({ customerReference: 'a'.repeat(31) });
    expect(reference.errors?.['tooLong']).toBeTrue();
  });

  // AC-013-03
  it('an invalid reference blocks "Continuar" and shows the readable message on the field', () => {
    create();
    setValues({ billerId: 'northern-electric', accountNumber: '0000000001', customerReference: '12', amount: '10,00' });
    expect(text()).toContain('Número de cliente que figura en tu factura');
    component.form.controls.customerReference.markAsTouched();
    fixture.detectChanges();

    expect(continueButton().disabled).toBeTrue();
    expect(root().querySelector('mat-error')?.textContent).toContain('El número de cliente no es válido para este servicio');
  });

  // AC-013-02
  it('validates the amount like the other forms and does not block an amount above the balance', () => {
    create();
    const amount = component.form.controls.amount;

    setValues({ amount: '' });
    expect(amount.errors?.['required']).toBeTrue();
    setValues({ amount: '10,555' });
    expect(amount.errors?.['amountFormat']).toBeTrue();
    setValues({ amount: '0,00' });
    expect(amount.errors?.['amountNotPositive']).toBeTrue();
    setValues({ amount: '1000000,01' });
    expect(amount.errors?.['amountTooLarge']).toBeTrue();
    setValues({ amount: '1000000,00' });
    expect(amount.valid).toBeTrue();

    setValues({ billerId: 'northern-electric', accountNumber: '0000000001', customerReference: '00123456', amount: '900000,00' });
    expect(continueButton().disabled).toBeFalse();
    expect(text()).toContain('$ 500.000,00');
  });

  // AC-013-02
  it('preselects the biller and account from the query params when valid and of the same currency', () => {
    query = { biller: 'northern-electric', account: '0000000001' };
    create();

    expect(component.form.controls.billerId.value).toBe('northern-electric');
    expect(component.form.controls.accountNumber.value).toBe('0000000001');
  });

  it('ignores an unknown biller, an unknown account or an account of another currency in the query params', () => {
    query = { biller: 'nope', account: '9999999999' };
    create();
    expect(component.form.controls.billerId.value).toBe('');
    expect(component.form.controls.accountNumber.value).toBe('');

    query = { biller: 'northern-electric', account: '0000000002' };
    create();
    expect(component.form.controls.billerId.value).toBe('northern-electric');
    expect(component.form.controls.accountNumber.value).toBe('');
  });

  it('preselects only the account when the link comes from an account page', () => {
    query = { account: '0000000002' };
    create();

    expect(component.form.controls.accountNumber.value).toBe('0000000002');
    expect(component.form.controls.billerId.value).toBe('');
  });

  // AC-013-02
  it('the confirmation warns, without blocking, when the amount is above the account balance', () => {
    create();
    setValues({ billerId: 'northern-electric', accountNumber: '0000000001', customerReference: '00123456', amount: '500000,01' });
    component.goToConfirmation();
    fixture.detectChanges();
    expect(component.amountExceedsBalance()).toBeTrue();
    expect(text()).toContain('mayor al saldo disponible');
    const confirmButton = Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes('Pagar')) as HTMLButtonElement | undefined;
    expect(confirmButton?.disabled).toBeFalse();
  });

  it('does not warn when the amount equals or is below the balance', () => {
    create();
    setValues({ billerId: 'northern-electric', accountNumber: '0000000001', customerReference: '00123456', amount: '500000,00' });
    expect(component.amountExceedsBalance()).toBeFalse();
    component.goToConfirmation();
    fixture.detectChanges();
    expect(text()).not.toContain('mayor al saldo disponible');
  });

  // AC-013-04
  it('"Continuar" is disabled until the form is valid and nothing is sent before the confirmation', () => {
    create();
    expect(continueButton().disabled).toBeTrue();

    fillValid();
    expect(continueButton().disabled).toBeFalse();
    continueButton().click();
    fixture.detectChanges();

    expect(component.step()).toBe('confirm');
    expect(payments.create).not.toHaveBeenCalled();
  });

  // AC-013-04
  it('the confirmation summarizes biller with category, trimmed reference, account and amount with currency', () => {
    create();
    setValues({ billerId: 'northern-electric', accountNumber: '0000000001', customerReference: '  00123456 ', amount: '15000,5' });
    component.goToConfirmation();
    fixture.detectChanges();

    const content = text();
    expect(content).toContain('Northern Electric · Electricidad');
    expect(content).toContain('00123456');
    expect(content).toContain('Caja de ahorro · ARS · 0000 000 001');
    expect(content).toContain('$ 15.000,50');
    expect(document.activeElement?.textContent).toContain('Revisá los datos');
  });

  it('"Volver" goes back to the form keeping the values', () => {
    create();
    goToConfirmation();

    (Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes('Volver')) as HTMLButtonElement).click();
    fixture.detectChanges();

    expect(component.step()).toBe('form');
    expect(component.form.getRawValue()).toEqual({
      billerId: 'northern-electric',
      accountNumber: '0000000001',
      customerReference: '00123456',
      amount: '15000,00'
    });
  });

  // AC-013-04
  it('confirm sends the POST once with the trimmed reference and a normalized amount, and opens the detail on 202', () => {
    create();
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
    setValues({ billerId: 'northern-electric', accountNumber: '0000000001', customerReference: ' 00123456 ', amount: '15000,5' });
    component.goToConfirmation();
    fixture.detectChanges();

    confirmButton().click();
    fixture.detectChanges();

    expect(payments.create).toHaveBeenCalledOnceWith({
      accountNumber: '0000000001',
      billerId: 'northern-electric',
      customerReference: '00123456',
      amount: '15000.50'
    });
    expect(navigate).toHaveBeenCalledWith(['/payments', 'p-1']);
  });

  // AC-013-04
  it('does not send a second POST while one is in flight or after it was accepted', () => {
    const inFlight = new Subject<HttpResponse<CreatePaymentResponse>>();
    payments.create.and.returnValue(inFlight);
    create();
    spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
    goToConfirmation();

    component.confirm();
    component.confirm();
    fixture.detectChanges();
    expect(payments.create).toHaveBeenCalledTimes(1);
    expect(confirmButton()?.disabled ?? true).toBeTrue();

    inFlight.next(new HttpResponse({ status: 202, body: { id: 'p-1', status: 'PENDING' } }));
    inFlight.complete();
    component.confirm();
    expect(payments.create).toHaveBeenCalledTimes(1);
  });

  // AC-013-03
  it('INVALID_CUSTOMER_REFERENCE goes back to the form with the message on the reference field', () => {
    payments.create.and.returnValue(throwError(() => problem(422, 'INVALID_CUSTOMER_REFERENCE')));
    create();
    goToConfirmation();

    component.confirm();
    fixture.detectChanges();

    expect(component.step()).toBe('form');
    expect(component.serverError('customerReference')).toBe('errors.INVALID_CUSTOMER_REFERENCE');
    expect(root().querySelector('mat-error')?.textContent).toContain('El número de cliente no es válido para este servicio');
    expect(continueButton().disabled).toBeTrue();
  });

  it('maps CURRENCY_MISMATCH and ACCOUNT_NOT_FOUND to the account, BILLER_NOT_FOUND to the biller', () => {
    const cases: [string, number, 'accountNumber' | 'billerId'][] = [
      ['CURRENCY_MISMATCH', 422, 'accountNumber'],
      ['ACCOUNT_NOT_FOUND', 404, 'accountNumber'],
      ['BILLER_NOT_FOUND', 422, 'billerId']
    ];
    for (const [code, status, field] of cases) {
      payments.create.and.returnValue(throwError(() => problem(status, code)));
      create();
      goToConfirmation();
      component.confirm();
      fixture.detectChanges();

      expect(component.step()).withContext(code).toBe('form');
      expect(component.serverError(field)).withContext(code).not.toBeNull();
      expect(root().querySelector('mat-error')).withContext(code).not.toBeNull();
      fixture.destroy();
    }
  });

  it('CURRENCY_MISMATCH uses a message that talks about the account and the biller', () => {
    payments.create.and.returnValue(throwError(() => problem(422, 'CURRENCY_MISMATCH')));
    create();
    goToConfirmation();
    component.confirm();
    fixture.detectChanges();

    expect(component.serverError('accountNumber')).toBe('payments.form.account.currencyMismatch');
    expect(text()).toContain('La cuenta y el servicio tienen monedas distintas');
  });

  it('VALIDATION_ERROR puts each field error next to its field', () => {
    payments.create.and.returnValue(
      throwError(() => problem(400, 'VALIDATION_ERROR', [{ field: 'amount', message: 'bad' }, { field: 'customerReference', message: 'bad' }]))
    );
    create();
    goToConfirmation();

    component.confirm();
    fixture.detectChanges();

    expect(component.step()).toBe('form');
    expect(component.serverError('amount')).toBe('errors.field.amount');
    expect(component.serverError('customerReference')).toBe('errors.field.customerReference');
  });

  it('editing a field clears the server error and enables "Continuar" again', () => {
    payments.create.and.returnValue(throwError(() => problem(422, 'INVALID_CUSTOMER_REFERENCE')));
    create();
    goToConfirmation();
    component.confirm();
    fixture.detectChanges();

    setValues({ customerReference: '00123457' });

    expect(component.serverError('customerReference')).toBeNull();
    expect(continueButton().disabled).toBeFalse();
  });

  it('an error without a field stays on the confirmation with the message, and allows trying again', () => {
    payments.create.and.returnValue(throwError(() => problem(500, 'INTERNAL_ERROR')));
    create();
    goToConfirmation();

    component.confirm();
    fixture.detectChanges();

    expect(component.step()).toBe('confirm');
    expect(root().querySelector('[role="alert"]')?.textContent).toContain('Algo salió mal');
    expect(confirmButton().disabled).toBeFalse();
  });

  it('a network error says the outcome is unknown and points to the list', () => {
    payments.create.and.returnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
    create();
    goToConfirmation();

    component.confirm();
    fixture.detectChanges();

    expect(component.step()).toBe('confirm');
    expect(text()).toContain('No pudimos confirmar si el pago se envió');
    expect(root().querySelector('a[href="/payments"]')).not.toBeNull();
  });

  // AC-013-08
  it('shows the form in English when the language is English', () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [NewPaymentComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('en'),
        provideRouter([]),
        { provide: PaymentsService, useValue: payments },
        { provide: AccountsService, useValue: { list: () => of(accounts) } },
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({}) } } }
      ]
    });
    create();

    expect(text()).toContain('Pay a bill');
    expect(text()).toContain('Customer number shown on your bill');
  });
});
