import { HttpResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { PurchaseResponse } from '../../../../core/api/models';
import { MERCHANTS, card, purchase } from '../../../../../testing/card-fixtures';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { problem } from '../../../../../testing/loan-fixtures';
import { CardsService, NoCardError } from '../../services/cards.service';
import { NewPurchaseComponent } from './new-purchase.component';

describe('NewPurchaseComponent', () => {
  let fixture: ComponentFixture<NewPurchaseComponent>;
  let component: NewPurchaseComponent;
  let service: { loadCard: jasmine.Spy; merchants: jasmine.Spy; createPurchase: jasmine.Spy };
  let navigate: jasmine.Spy;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /** Text without whitespace: labels and values are separate elements. */
  function text(): string {
    return (root().textContent ?? '').replace(/\s+/g, '');
  }

  function has(expected: string): boolean {
    return text().includes(expected.replace(/\s+/g, ''));
  }

  function create(): void {
    fixture = TestBed.createComponent(NewPurchaseComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  function fill(merchantId: string, amount: string, installments = 1): void {
    component.form.patchValue({ merchantId, amount, installments });
    fixture.detectChanges();
  }

  function continueButton(): HTMLButtonElement {
    return root().querySelector<HTMLButtonElement>('button[type="submit"]')!;
  }

  function confirmButton(): HTMLButtonElement {
    return root().querySelectorAll<HTMLButtonElement>('.hb-step-actions button')[1];
  }

  function goToConfirm(merchant = 'urban-market', amount = '1000,00', installments = 3): void {
    fill(merchant, amount, installments);
    continueButton().click();
    fixture.detectChanges();
  }

  const created = (body: PurchaseResponse = purchase()) => of(new HttpResponse<PurchaseResponse>({ status: 201, body }));

  beforeEach(() => {
    service = {
      loadCard: jasmine.createSpy('loadCard').and.returnValue(of(card())),
      merchants: jasmine.createSpy('merchants').and.returnValue(of(MERCHANTS)),
      createPurchase: jasmine.createSpy('createPurchase').and.callFake(() => created())
    };
    TestBed.configureTestingModule({
      imports: [NewPurchaseComponent, NoopAnimationsModule],
      providers: [provideI18nTesting('es'), provideRouter([]), { provide: CardsService, useValue: service }]
    });
    navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
  });

  describe('loading', () => {
    // AC-017-11
    it('shows a skeleton while loading and an error state with "Reintentar"', () => {
      const pending = new Subject<never>();
      service.merchants.and.returnValue(pending);
      create();
      expect(root().querySelector('.hb-skeleton')).not.toBeNull();

      pending.error(problem(500, 'INTERNAL_ERROR'));
      fixture.detectChanges();
      expect(root().querySelector('app-error-state')).not.toBeNull();

      service.merchants.and.returnValue(of(MERCHANTS));
      Array.from(root().querySelectorAll('button')).find((b) => b.textContent?.includes('Reintentar'))!.click();
      fixture.detectChanges();
      expect(root().querySelector('form')).not.toBeNull();
    });

    it('without a card goes to /cards', () => {
      service.loadCard.and.returnValue(of(null));
      create();
      expect(navigate).toHaveBeenCalledWith(['/cards']);
    });

    // AC-017-06
    it('a BLOCKED card shows the banner and no form', () => {
      service.loadCard.and.returnValue(of(card({ status: 'BLOCKED' })));
      create();
      expect(root().querySelector('app-card-blocked-banner')).not.toBeNull();
      expect(has('Tu tarjeta está bloqueada para compras')).toBeTrue();
      expect(root().querySelector('form')).toBeNull();
    });
  });

  describe('form', () => {
    // AC-017-04
    it('lists the merchants of the catalog with their translated category, in the API order', () => {
      create();
      root().querySelector<HTMLElement>('mat-select[formcontrolname="merchantId"] .mat-mdc-select-trigger')!.click();
      fixture.detectChanges();
      const options = Array.from(document.querySelectorAll('mat-option')).map((o) => (o.textContent ?? '').replace(/\s+/g, ' ').trim());
      expect(options.length).toBe(3);
      expect(options[0]).toContain('Casa Bistro · Restaurantes');
      expect(options[1]).toContain('Pixel Store · Electrónica');
      expect(options[2]).toContain('Urban Market · Supermercado');
    });

    it('shows the available credit as a hint and the "sin interés" text', () => {
      create();
      expect(has('Disponible: $ 468.500,00')).toBeTrue();
      expect(has('Sin interés')).toBeTrue();
    });

    it('offers 1, 3, 6 and 12 installments as a radio group', () => {
      create();
      const labels = Array.from(root().querySelectorAll('mat-radio-button')).map((r) => (r.textContent ?? '').replace(/\s+/g, ' ').trim());
      expect(labels).toEqual(['1 pago', '3 cuotas', '6 cuotas', '12 cuotas']);
    });

    // AC-017-05
    it('rejects an amount above the available credit and accepts the exact available credit', () => {
      create();
      fill('urban-market', '468500,01');
      component.form.controls.amount.markAsTouched();
      fixture.detectChanges();
      expect(component.form.controls.amount.errors?.['exceedsCredit']).toBeTrue();
      expect(has('Supera tu disponible')).toBeTrue();
      expect(continueButton().disabled).toBeTrue();

      fill('urban-market', '468500,00');
      expect(component.form.controls.amount.errors).toBeNull();
      expect(continueButton().disabled).toBeFalse();
    });

    // AC-017-05
    it('rejects installments when the amount is below n x 1.00 and says the minimum', () => {
      create();
      fill('urban-market', '2,99', 3);
      expect(component.form.controls.installments.errors?.['minPerInstallment']).toBeTrue();
      expect(has('Con 3 cuotas el monto mínimo es $ 3,00')).toBeTrue();
      expect(continueButton().disabled).toBeTrue();

      fill('urban-market', '3,00', 3);
      expect(component.form.controls.installments.errors).toBeNull();
      expect(continueButton().disabled).toBeFalse();

      fill('urban-market', '2,99', 1);
      expect(component.form.controls.installments.errors).toBeNull();
    });

    // AC-017-04
    it('previews every installment option with the SPEC-016 split and the last-installment note', () => {
      create();
      fill('urban-market', '1000,00', 3);

      const labels = Array.from(root().querySelectorAll('mat-radio-button')).map((r) => (r.textContent ?? '').replace(/\s+/g, ''));
      expect(labels[0]).toContain('1pago$1.000,00');
      expect(labels[1]).toContain('3×$333,33');
      expect(labels[2]).toContain('6×$166,67');
      expect(labels[3]).toContain('12×$83,33');
      const live = root().querySelector('.hb-installments__live')!;
      expect(live.getAttribute('aria-live')).toBe('polite');
      expect((live.textContent ?? '').replace(/\s+/g, '')).toContain('Laúltimacuotaesde$333,34');
    });

    it('shows no preview while the amount is invalid, and no last-installment note when all are equal', () => {
      create();
      fill('urban-market', '', 3);
      expect(root().querySelector('.hb-installments__amount')).toBeNull();

      fill('urban-market', '999,00', 3);
      expect(has('La última cuota')).toBeFalse();
    });
  });

  describe('confirmation and result', () => {
    // AC-017-04
    it('goes to a confirmation with the summary and sends nothing before "Confirmar"', () => {
      create();
      goToConfirm();

      expect(has('Confirmá tu compra')).toBeTrue();
      expect(has('Urban Market · Supermercado')).toBeTrue();
      expect(has('$ 1.000,00')).toBeTrue();
      expect(has('3 cuotas de $ 333,33')).toBeTrue();
      expect(has('La última cuota es de $ 333,34')).toBeTrue();
      expect(has('Se factura a partir del resumen que cierra el')).toBeTrue();
      expect(has('Disponible después')).toBeFalse();
      expect(service.createPurchase).not.toHaveBeenCalled();
    });

    it('"Volver" keeps the values', () => {
      create();
      goToConfirm();
      Array.from(root().querySelectorAll('button')).find((b) => b.textContent?.includes('Volver'))!.click();
      fixture.detectChanges();

      expect(component.form.getRawValue()).toEqual({ merchantId: 'urban-market', amount: '1000,00', installments: 3 });
      expect(root().querySelector('form')).not.toBeNull();
    });

    // AC-017-04
    it('"Confirmar" sends the POST once with the API amount format', () => {
      create();
      goToConfirm();
      confirmButton().click();
      fixture.detectChanges();

      expect(service.createPurchase).toHaveBeenCalledOnceWith({ merchantId: 'urban-market', amount: '1000.00', installments: 3 });
    });

    // AC-017-04
    it('is disabled while in flight: no double submit', () => {
      const pending = new Subject<HttpResponse<PurchaseResponse>>();
      service.createPurchase.and.returnValue(pending);
      create();
      goToConfirm();
      confirmButton().click();
      fixture.detectChanges();
      expect(confirmButton().disabled).toBeTrue();
      confirmButton().click();
      component.confirm();
      expect(service.createPurchase).toHaveBeenCalledTimes(1);
    });

    // AC-017-04
    it('shows the purchase as the API returned it, with its installment rows', () => {
      service.createPurchase.and.returnValue(created(purchase({ amount: '1000.00' })));
      create();
      goToConfirm();
      confirmButton().click();
      fixture.detectChanges();

      expect(has('Compra realizada')).toBeTrue();
      expect(has('Urban Market · Supermercado')).toBeTrue();
      const rows = Array.from(root().querySelectorAll('.hb-rows li')).map((r) => (r.textContent ?? '').replace(/\s+/g, ''));
      expect(rows).toEqual([
        'Cuota1de3$333,33Sefacturaenelresumen3',
        'Cuota2de3$333,33Pendientedefacturar',
        'Cuota3de3$333,34Pendientedefacturar'
      ]);
      const links = Array.from(root().querySelectorAll('a')).map((a) => a.getAttribute('href'));
      expect(links).toContain('/cards?tab=purchases');
    });

    it('moves the focus to the success heading', async () => {
      create();
      goToConfirm();
      confirmButton().click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement).toBe(root().querySelector('h2.hb-success-heading'));
    });

    it('"Otra compra" starts an empty form and the POST can be sent again', () => {
      create();
      goToConfirm();
      confirmButton().click();
      fixture.detectChanges();
      Array.from(root().querySelectorAll('button')).find((b) => b.textContent?.includes('Otra compra'))!.click();
      fixture.detectChanges();

      expect(root().querySelector('form')).not.toBeNull();
      expect(component.form.getRawValue()).toEqual({ merchantId: '', amount: '', installments: 1 });
      expect(service.loadCard).toHaveBeenCalledTimes(2);

      goToConfirm();
      confirmButton().click();
      expect(service.createPurchase).toHaveBeenCalledTimes(2);
    });
  });

  describe('errors', () => {
    function submitWith(error: unknown): void {
      service.createPurchase.and.returnValue(throwError(() => error));
      create();
      goToConfirm();
      confirmButton().click();
      fixture.detectChanges();
    }

    // AC-017-05
    it('MERCHANT_NOT_FOUND goes back to the form with the error on the merchant', () => {
      submitWith(problem(422, 'MERCHANT_NOT_FOUND'));
      expect(root().querySelector('form')).not.toBeNull();
      expect(component.form.controls.merchantId.errors?.['server']).toBe('errors.MERCHANT_NOT_FOUND');
      expect(has('Ese comercio no está disponible')).toBeTrue();
    });

    // AC-017-05
    it('INSTALLMENTS_NOT_OFFERED goes on the installments', () => {
      submitWith(problem(422, 'INSTALLMENTS_NOT_OFFERED'));
      expect(component.form.controls.installments.errors?.['server']).toBe('errors.INSTALLMENTS_NOT_OFFERED');
      expect(has('Esa cantidad de cuotas no está disponible')).toBeTrue();
    });

    // AC-017-05
    it('AMOUNT_TOO_LOW_FOR_INSTALLMENTS goes on the installments', () => {
      submitWith(problem(422, 'AMOUNT_TOO_LOW_FOR_INSTALLMENTS'));
      expect(component.form.controls.installments.errors?.['server']).toBe('errors.AMOUNT_TOO_LOW_FOR_INSTALLMENTS');
    });

    // AC-017-05
    it('INSUFFICIENT_CREDIT goes on the amount', () => {
      submitWith(problem(422, 'INSUFFICIENT_CREDIT'));
      expect(component.form.controls.amount.errors?.['server']).toBe('errors.INSUFFICIENT_CREDIT');
      expect(has('El monto supera tu crédito disponible')).toBeTrue();
      expect(continueButton().disabled).toBeTrue();
    });

    it('the server error goes away when the user edits the field', () => {
      submitWith(problem(422, 'INSUFFICIENT_CREDIT'));
      component.form.controls.amount.setValue('900,00');
      fixture.detectChanges();
      expect(component.form.controls.amount.errors).toBeNull();
      expect(continueButton().disabled).toBeFalse();
    });

    // AC-017-06
    it('CARD_BLOCKED shows the banner, reloads the card and announces it', () => {
      submitWith(problem(422, 'CARD_BLOCKED'));
      expect(root().querySelector('form')).toBeNull();
      expect(root().querySelector('app-card-blocked-banner .hb-blocked-banner')!.getAttribute('role')).toBe('alert');
      expect(service.loadCard).toHaveBeenCalledTimes(2);
    });

    // AC-017-05
    it('VALIDATION_ERROR puts each message on its field', () => {
      submitWith(
        problem(400, 'VALIDATION_ERROR', [
          { field: 'amount', message: 'x' },
          { field: 'installments', message: 'y' }
        ])
      );
      expect(component.form.controls.amount.errors?.['server']).toBe('errors.field.amount');
      expect(component.form.controls.installments.errors?.['server']).toBe('errors.field.installments');
    });

    it('CARD_NOT_FOUND goes to /cards', () => {
      submitWith(problem(404, 'CARD_NOT_FOUND'));
      expect(navigate).toHaveBeenCalledWith(['/cards']);
    });

    it('NoCardError from the service goes to /cards', () => {
      submitWith(new NoCardError());
      expect(navigate).toHaveBeenCalledWith(['/cards']);
    });

    it('other errors stay on the confirmation with a readable message and can be retried', () => {
      submitWith(problem(500, 'INTERNAL_ERROR'));
      expect(has('Confirmá tu compra')).toBeTrue();
      expect(root().querySelector('[role="alert"]')!.textContent).toBeTruthy();
      expect(confirmButton().disabled).toBeFalse();
    });

    it('an unknown outcome (network error) tells the user to check the purchases', () => {
      submitWith(problem(0, 'X'));
      expect(has('No pudimos confirmar si la compra se hizo')).toBeTrue();
      expect(root().querySelector('a[href="/cards?tab=purchases"]')).not.toBeNull();
    });
  });
});
