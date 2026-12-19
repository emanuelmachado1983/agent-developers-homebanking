import { HttpResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { CardPaymentResponse, CardResponse, CreateCardPaymentResponse } from '../../../../core/api/models';
import { card, cardPayment, lastStatement, pageOf } from '../../../../../testing/card-fixtures';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { ARS_ACCOUNT, USD_ACCOUNT, problem } from '../../../../../testing/loan-fixtures';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { CardsService } from '../../services/cards.service';
import { PayComponent } from './pay.component';

describe('PayComponent', () => {
  let fixture: ComponentFixture<PayComponent>;
  let component: PayComponent;
  let service: { loadCard: jasmine.Spy; payments: jasmine.Spy; createPayment: jasmine.Spy };
  let accounts: { list: jasmine.Spy };
  let navigate: jasmine.Spy;
  let query: Record<string, string>;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function squash(value: string | null | undefined): string {
    return (value ?? '').replace(/\s+/g, '');
  }

  function has(expected: string): boolean {
    return squash(root().textContent).includes(squash(expected));
  }

  function create(): void {
    fixture = TestBed.createComponent(PayComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  function withCard(overrides: Partial<CardResponse> = {}): void {
    service.loadCard.and.returnValue(of(card({ lastStatement: lastStatement(), ...overrides })));
  }

  function options(): string[] {
    return Array.from(root().querySelectorAll('mat-radio-button')).map((r) => squash(r.textContent));
  }

  function choose(option: 'total' | 'minimum' | 'other'): void {
    component.form.controls.option.setValue(option);
    fixture.detectChanges();
  }

  function continueButton(): HTMLButtonElement {
    return root().querySelector<HTMLButtonElement>('button[type="submit"]')!;
  }

  function confirmButton(): HTMLButtonElement {
    return root().querySelectorAll<HTMLButtonElement>('.hb-step-actions button')[1];
  }

  function goToConfirm(option: 'total' | 'minimum' | 'other' = 'total', other = ''): void {
    choose(option);
    component.form.patchValue({ accountNumber: '0000000001', otherAmount: other });
    fixture.detectChanges();
    continueButton().click();
    fixture.detectChanges();
  }

  const accepted = () => of(new HttpResponse<CreateCardPaymentResponse>({ status: 202, body: { id: 'cp-9', status: 'PENDING' } }));

  beforeEach(() => {
    query = {};
    service = {
      loadCard: jasmine.createSpy('loadCard').and.returnValue(of(card({ lastStatement: lastStatement() }))),
      payments: jasmine.createSpy('payments').and.returnValue(of(pageOf<CardPaymentResponse>([]))),
      createPayment: jasmine.createSpy('createPayment').and.callFake(() => accepted())
    };
    accounts = { list: jasmine.createSpy('list').and.returnValue(of([ARS_ACCOUNT, USD_ACCOUNT])) };
    TestBed.configureTestingModule({
      imports: [PayComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: CardsService, useValue: service },
        { provide: AccountsService, useValue: accounts },
        { provide: ActivatedRoute, useValue: { snapshot: { get queryParamMap() { return convertToParamMap(query); } } } }
      ]
    });
    navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
  });

  describe('states of the page', () => {
    // AC-017-11
    it('shows a skeleton while loading and an error state with "Reintentar"', () => {
      const pending = new Subject<CardResponse | null>();
      service.loadCard.and.returnValue(pending);
      create();
      expect(root().querySelector('.hb-skeleton')).not.toBeNull();

      pending.error(problem(500, 'INTERNAL_ERROR'));
      fixture.detectChanges();
      expect(root().querySelector('app-error-state')).not.toBeNull();
    });

    // AC-017-08
    it('without a statement shows "No tenés saldo para pagar" and no form', () => {
      service.loadCard.and.returnValue(of(card()));
      create();
      expect(has('No tenés saldo para pagar')).toBeTrue();
      expect(root().querySelector('form')).toBeNull();
      expect(root().querySelector('a[href="/cards"]')).not.toBeNull();
    });

    // AC-017-08
    it('with an outstanding of 0.00 shows "No tenés saldo para pagar" and no form', () => {
      withCard({ lastStatement: lastStatement({ outstanding: '0.00', minimumCovered: true }) });
      create();
      expect(has('No tenés saldo para pagar')).toBeTrue();
      expect(root().querySelector('form')).toBeNull();
    });

    // AC-017-08
    it('with a PENDING payment on load shows "Ya tenés un pago en proceso" and a link to it', () => {
      service.payments.and.returnValue(of(pageOf([cardPayment('PENDING')])));
      create();
      expect(service.payments).toHaveBeenCalledOnceWith(0, 1);
      expect(has('Ya tenés un pago en proceso')).toBeTrue();
      expect(root().querySelector('a[href="/cards/payments/cp-1"]')).not.toBeNull();
      expect(root().querySelector('form')).toBeNull();
    });

    it('a newest payment that is not PENDING does not block the form', () => {
      service.payments.and.returnValue(of(pageOf([cardPayment('COMPLETED')])));
      create();
      expect(root().querySelector('form')).not.toBeNull();
    });

    it('without a card goes to /cards', () => {
      service.loadCard.and.returnValue(of(null));
      create();
      expect(navigate).toHaveBeenCalledWith(['/cards']);
    });
  });

  describe('options', () => {
    // AC-017-08
    it('offers total (default), minimum and other, each with its amount', () => {
      create();
      expect(options()).toEqual(['Saldototal$11.500,00', 'Pagomínimo$2.300,00', 'Otromonto']);
      expect(component.option()).toBe('total');
      expect(component.amountToPay()).toBe('11500.00');
      expect(has('Resumen 2')).toBeTrue();
      expect(has('Vencimiento')).toBeTrue();
    });

    // AC-017-08
    it('the minimum is what is left of it after what was paid since the closing', () => {
      withCard({ lastStatement: lastStatement({ paidSinceClosing: '1000.00', outstanding: '10500.00' }) });
      create();
      expect(options()[1]).toBe('Pagomínimo$1.300,00');
      choose('minimum');
      expect(component.amountToPay()).toBe('1300.00');
    });

    // AC-017-08
    it('hides the minimum when it is already covered', () => {
      withCard({ lastStatement: lastStatement({ paidSinceClosing: '2300.00', outstanding: '9200.00', minimumCovered: true }) });
      create();
      expect(options()).toEqual(['Saldototal$9.200,00', 'Otromonto']);
    });

    // AC-017-08
    it('hides the minimum when it equals the total', () => {
      withCard({ lastStatement: lastStatement({ outstanding: '1500.00', totalBalance: '1500.00' }) });
      create();
      expect(options()).toEqual(['Saldototal$1.500,00', 'Otromonto']);
    });

    // AC-017-08
    it('other amount: required, positive, at most the outstanding balance', () => {
      create();
      expect(component.form.controls.otherAmount.disabled).toBeTrue();
      choose('other');
      expect(component.form.controls.otherAmount.enabled).toBeTrue();
      expect(continueButton().disabled).toBeTrue();

      component.form.patchValue({ accountNumber: '0000000001', otherAmount: '11500,01' });
      component.form.controls.otherAmount.markAsTouched();
      fixture.detectChanges();
      expect(component.form.controls.otherAmount.errors?.['exceedsOutstanding']).toBeTrue();
      expect(has('No puede superar el saldo a pagar')).toBeTrue();
      expect(continueButton().disabled).toBeTrue();

      component.form.patchValue({ otherAmount: '0,00' });
      expect(component.form.controls.otherAmount.errors?.['amountNotPositive']).toBeTrue();

      component.form.patchValue({ otherAmount: '0,01' });
      fixture.detectChanges();
      expect(component.form.controls.otherAmount.errors).toBeNull();
      expect(continueButton().disabled).toBeFalse();

      component.form.patchValue({ otherAmount: '11500,00' });
      expect(component.form.controls.otherAmount.errors).toBeNull();
      expect(component.amountToPay()).toBe('11500.00');
    });
  });

  describe('account', () => {
    // AC-017-08
    it('lists only the ARS accounts', () => {
      create();
      expect(component.accounts().map((a) => a.accountNumber)).toEqual(['0000000001']);
      root().querySelector<HTMLElement>('mat-select .mat-mdc-select-trigger')!.click();
      fixture.detectChanges();
      expect(document.querySelectorAll('mat-option').length).toBe(1);
    });

    it('without an ARS account says so, links to the accounts and does not allow to continue', () => {
      accounts.list.and.returnValue(of([USD_ACCOUNT]));
      create();
      expect(has('Necesitás una cuenta en pesos para pagar tu tarjeta')).toBeTrue();
      expect(root().querySelector('a[href="/accounts"]')).not.toBeNull();
      expect(continueButton().disabled).toBeTrue();
    });

    it('preselects the account of ?account= when it is a valid ARS account', () => {
      query = { account: '0000000001' };
      create();
      expect(component.form.controls.accountNumber.value).toBe('0000000001');
      expect(continueButton().disabled).toBeFalse();
    });

    it('ignores ?account= when it is not an ARS account', () => {
      query = { account: '0000000002' };
      create();
      expect(component.form.controls.accountNumber.value).toBe('');
    });

    // AC-017-08
    it('warns, without blocking, when the account balance is below the amount', () => {
      accounts.list.and.returnValue(of([{ ...ARS_ACCOUNT, balance: '100.00' }]));
      create();
      component.form.patchValue({ accountNumber: '0000000001' });
      fixture.detectChanges();
      expect(has('El saldo de la cuenta puede no alcanzar')).toBeTrue();
      expect(continueButton().disabled).toBeFalse();
    });

    it('does not warn when the balance covers the amount', () => {
      create();
      component.form.patchValue({ accountNumber: '0000000001' });
      fixture.detectChanges();
      expect(has('El saldo de la cuenta puede no alcanzar')).toBeFalse();
    });
  });

  describe('confirmation', () => {
    // AC-017-08
    it('shows the summary and sends nothing before "Confirmar"', () => {
      create();
      goToConfirm('minimum');
      expect(has('Confirmá tu pago')).toBeTrue();
      expect(has('Pago mínimo')).toBeTrue();
      expect(has('$ 2.300,00')).toBeTrue();
      expect(has('0000 000 001')).toBeTrue();
      expect(has('Resumen 2')).toBeTrue();
      expect(service.createPayment).not.toHaveBeenCalled();
    });

    it('"Volver" keeps the values', () => {
      create();
      goToConfirm('other', '500,00');
      Array.from(root().querySelectorAll('button')).find((b) => b.textContent?.includes('Volver'))!.click();
      fixture.detectChanges();
      expect(component.form.controls.otherAmount.value).toBe('500,00');
      expect(component.form.controls.option.value).toBe('other');
      expect(root().querySelector('form')).not.toBeNull();
    });

    // AC-017-08
    it('sends the POST once with the amount in the API format and opens the payment on 202', () => {
      create();
      goToConfirm('other', '500,5');
      confirmButton().click();
      fixture.detectChanges();

      expect(service.createPayment).toHaveBeenCalledOnceWith({ accountNumber: '0000000001', amount: '500.50' });
      expect(navigate).toHaveBeenCalledWith(['/cards/payments', 'cp-9']);
    });

    it('the total sends the outstanding exactly as the API gave it', () => {
      create();
      goToConfirm('total');
      confirmButton().click();
      expect(service.createPayment).toHaveBeenCalledOnceWith({ accountNumber: '0000000001', amount: '11500.00' });
    });

    // AC-017-08
    it('is disabled while in flight and after success: no double submit', () => {
      const pending = new Subject<HttpResponse<CreateCardPaymentResponse>>();
      service.createPayment.and.returnValue(pending);
      create();
      goToConfirm();
      confirmButton().click();
      fixture.detectChanges();
      expect(confirmButton().disabled).toBeTrue();
      component.confirm();
      expect(service.createPayment).toHaveBeenCalledTimes(1);

      pending.next(new HttpResponse({ status: 202, body: { id: 'cp-9', status: 'PENDING' } }));
      component.confirm();
      expect(service.createPayment).toHaveBeenCalledTimes(1);
    });
  });

  describe('errors', () => {
    function submitWith(error: unknown, option: 'total' | 'minimum' | 'other' = 'total', other = ''): void {
      service.createPayment.and.returnValue(throwError(() => error));
      create();
      goToConfirm(option, other);
      confirmButton().click();
      fixture.detectChanges();
    }

    // AC-017-08
    it('ACCOUNT_NOT_FOUND and CURRENCY_NOT_SUPPORTED go back to the form with the error on the account', () => {
      submitWith(problem(404, 'ACCOUNT_NOT_FOUND'));
      expect(root().querySelector('form')).not.toBeNull();
      expect(component.form.controls.accountNumber.errors?.['server']).toBe('errors.ACCOUNT_NOT_FOUND');
    });

    it('CURRENCY_NOT_SUPPORTED goes on the account', () => {
      submitWith(problem(422, 'CURRENCY_NOT_SUPPORTED'));
      expect(component.form.controls.accountNumber.errors?.['server']).toBe('errors.CURRENCY_NOT_SUPPORTED');
    });

    // AC-017-08
    it('PAYMENT_EXCEEDS_BALANCE goes on the amount and reloads the card', () => {
      submitWith(problem(422, 'PAYMENT_EXCEEDS_BALANCE'), 'other', '100,00');
      expect(root().querySelector('form')).not.toBeNull();
      expect(has('El monto no puede superar el saldo a pagar')).toBeTrue();
      expect(service.loadCard).toHaveBeenCalledTimes(2);
      expect(continueButton().disabled).toBeTrue();
    });

    // AC-017-08
    it('NOTHING_TO_PAY shows the nothing-to-pay message', () => {
      submitWith(problem(422, 'NOTHING_TO_PAY'));
      expect(has('No tenés saldo para pagar')).toBeTrue();
      expect(root().querySelector('form')).toBeNull();
    });

    // AC-017-08
    it('PAYMENT_IN_PROGRESS shows the in-progress message with "Ver pago" when the list has a PENDING one', () => {
      service.payments.and.returnValues(of(pageOf<CardPaymentResponse>([])), of(pageOf([cardPayment('PENDING', { id: 'cp-5' })])));
      submitWith(problem(409, 'PAYMENT_IN_PROGRESS'));
      expect(has('Ya tenés un pago en proceso')).toBeTrue();
      expect(root().querySelector('a[href="/cards/payments/cp-5"]')).not.toBeNull();
    });

    it('PAYMENT_IN_PROGRESS without a PENDING payment in the list still shows the message', () => {
      submitWith(problem(409, 'PAYMENT_IN_PROGRESS'));
      expect(has('Ya tenés un pago en proceso')).toBeTrue();
      expect(root().querySelector('a[href^="/cards/payments/"]')).toBeNull();
    });

    // AC-017-08
    it('VALIDATION_ERROR puts each message on its field', () => {
      submitWith(problem(400, 'VALIDATION_ERROR', [{ field: 'accountNumber', message: 'x' }]));
      expect(component.form.controls.accountNumber.errors?.['server']).toBe('errors.field.accountNumber');
    });

    it('CARD_NOT_FOUND goes to /cards', () => {
      submitWith(problem(404, 'CARD_NOT_FOUND'));
      expect(navigate).toHaveBeenCalledWith(['/cards']);
    });

    it('other errors stay on the confirmation and can be retried', () => {
      submitWith(problem(500, 'INTERNAL_ERROR'));
      expect(has('Confirmá tu pago')).toBeTrue();
      expect(root().querySelector('[role="alert"]')).not.toBeNull();
      expect(confirmButton().disabled).toBeFalse();
    });

    it('an unknown outcome tells the user to check the card', () => {
      submitWith(problem(0, 'X'));
      expect(has('No pudimos confirmar si el pago se envió')).toBeTrue();
    });
  });

  describe('blocked card', () => {
    // AC-017-06
    it('shows the banner without the "Pagar ahora" link on the payment page', () => {
      withCard({ status: 'BLOCKED' });
      create();
      expect(root().querySelector('app-card-blocked-banner')).not.toBeNull();
      expect(root().querySelector('app-card-blocked-banner a')).toBeNull();
      expect(root().querySelector('form')).not.toBeNull();
    });
  });
});
