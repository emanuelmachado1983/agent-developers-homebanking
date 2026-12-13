import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { MatSnackBar } from '@angular/material/snack-bar';
import { By } from '@angular/platform-browser';
import { MatStepper } from '@angular/material/stepper';
import { Subject, of, throwError } from 'rxjs';
import { fakeAsync, tick } from '@angular/core/testing';
import { AccountResponse, CreateTransferResponse, ProblemDetail } from '../../../../core/api/models';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { TransfersService } from '../../services/transfers.service';
import { NewTransferComponent, isFocusableNow } from './new-transfer.component';
import { LanguageService } from '../../../../core/i18n/language.service';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';

const SOURCE: AccountResponse = {
  accountNumber: '0000000001',
  type: 'CAJA_AHORRO',
  currency: 'ARS',
  balance: '2000.00',
  status: 'ACTIVE',
  openedAt: '2026-01-01T00:00:00Z'
};

describe('isFocusableNow', () => {
  let host: HTMLElement;

  beforeEach(() => {
    host = document.createElement('div');
    document.body.appendChild(host);
  });

  afterEach(() => host.remove());

  it('is false for detached, hidden (visibility) or not rendered elements and true for visible ones', () => {
    const input = document.createElement('input');
    expect(isFocusableNow(input)).toBeFalse();

    host.appendChild(input);
    expect(isFocusableNow(input)).toBeTrue();

    host.style.visibility = 'hidden';
    expect(isFocusableNow(input)).toBeFalse();

    host.style.visibility = '';
    host.style.display = 'none';
    expect(isFocusableNow(input)).toBeFalse();
  });
});

describe('NewTransferComponent', () => {
  let fixture: ComponentFixture<NewTransferComponent>;
  let component: NewTransferComponent;
  let create: jasmine.Spy;
  let snackOpen: jasmine.Spy;
  let navigate: jasmine.Spy;

  beforeEach(() => {
    create = jasmine.createSpy('create').and.returnValue(
      of(new HttpResponse<CreateTransferResponse>({ status: 202, body: { id: 'transfer-1', status: 'PENDING' } }))
    );
    snackOpen = jasmine.createSpy('open');

    TestBed.configureTestingModule({
      imports: [NewTransferComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: AccountsService, useValue: { list: () => of([SOURCE]) } },
        { provide: TransfersService, useValue: { create } },
        { provide: MatSnackBar, useValue: { open: snackOpen } }
      ]
    });
    navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
    fixture = TestBed.createComponent(NewTransferComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  function fillForm(amount = '1500,50'): void {
    component.form.setValue({
      sourceAccountNumber: SOURCE.accountNumber,
      destinationAccountNumber: '0000000002',
      amount,
      description: 'Alquiler'
    });
    fixture.detectChanges();
  }

  // AC-005-07
  it('updates selected source, normalized amount and button label when the form values change', () => {
    expect(component.confirmLabel()).toBe('Transferir');

    fillForm();

    expect(component.selectedSource()).toEqual(SOURCE);
    expect(component.normalizedAmount()).toBe('1500.50');
    expect(component.confirmLabel()).toBe('Transferir $ 1.500,50');
  });

  it('flags an amount greater than the source balance', () => {
    fillForm('2500');
    expect(component.amountExceedsBalance()).toBeTrue();

    fillForm('100');
    expect(component.amountExceedsBalance()).toBeFalse();
  });

  it('shows the amount in the confirmation step', () => {
    fillForm();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('$ 1.500,50');
    expect(text).toContain('Transferir $ 1.500,50');
  });

  describe('language', () => {
    // AC-009-07
    it('in English accepts 1500.50, rejects 1500,50 and sends "1500.50"', () => {
      TestBed.inject(LanguageService).set('en');
      fixture.detectChanges(); // let the language change settle before the user types
      fillForm('1500,50');
      expect(component.form.controls.amount.errors).toEqual({ amountFormat: true });
      expect(component.normalizedAmount()).toBeNull();

      fillForm('1500.50');
      expect(component.form.controls.amount.valid).toBeTrue();
      expect(component.confirmLabel()).toBe('Transfer ARS\u00A01,500.50');

      component.confirm();
      expect(create).toHaveBeenCalledOnceWith(jasmine.objectContaining({ amount: '1500.50' }));
    });

    // AC-009-07
    it('in Spanish accepts 1500,50 and rejects 1500.50', () => {
      fillForm('1500.50');
      expect(component.form.controls.amount.errors).toEqual({ amountFormat: true });

      fillForm('1500,50');
      expect(component.form.controls.amount.valid).toBeTrue();
      expect(component.confirmLabel()).toBe('Transferir $\u00A01.500,50');
    });

    // AC-009-03
    it('changing the language keeps the typed values, revalidates the amount and updates texts and amounts', async () => {
      fillForm('1500,50');
      expect(component.form.controls.amount.valid).toBeTrue();

      TestBed.inject(LanguageService).set('en');
      await fixture.whenStable();
      fixture.detectChanges();

      // What was typed is kept; the valid amount gets the English decimal separator.
      expect(component.form.controls.amount.value).toBe('1500.50');
      expect(component.form.controls.destinationAccountNumber.value).toBe('0000000002');
      expect(component.form.controls.amount.valid).toBeTrue();
      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('h1')?.textContent).toContain('New transfer');
      expect(root.textContent).toContain('ARS\u00A02,000.00');
      expect(root.textContent).not.toContain('$\u00A02.000,00');
      expect(root.querySelector('input[formControlName="amount"]')?.getAttribute('placeholder')).toBe('0.00');
    });

    // AC-009-03
    it('EN 100.5 on the confirmation step becomes 100,5 in Spanish and keeps amount and button text', async () => {
      TestBed.inject(LanguageService).set('en');
      fillForm('100.5');
      expect(component.confirmLabel()).toBe('Transfer ARS 100.50');

      TestBed.inject(LanguageService).set('es');
      await fixture.whenStable();
      fixture.detectChanges();

      expect(component.form.controls.amount.value).toBe('100,5');
      expect(component.form.controls.amount.valid).toBeTrue();
      expect(component.normalizedAmount()).toBe('100.50');
      expect(component.confirmLabel()).toBe('Transferir $ 100,50');
      expect((fixture.nativeElement as HTMLElement).textContent).toContain('Transferir $ 100,50');
    });

    // AC-009-03
    it('ES 100,5 becomes 100.5 in English', async () => {
      fillForm('100,5');

      TestBed.inject(LanguageService).set('en');
      await fixture.whenStable();
      fixture.detectChanges();

      expect(component.form.controls.amount.value).toBe('100.5');
      expect(component.form.controls.amount.valid).toBeTrue();
      expect(component.confirmLabel()).toBe('Transfer ARS 100.50');
    });

    // AC-009-03
    it('an amount that was already invalid is left untouched when the language changes', async () => {
      fillForm('1.500,50');

      TestBed.inject(LanguageService).set('en');
      await fixture.whenStable();

      expect(component.form.controls.amount.value).toBe('1.500,50');
      expect(component.form.controls.amount.errors).toEqual({ amountFormat: true });
    });
  });

  // AC-005-07
  it('confirm() posts the normalized request once, shows a snackbar and navigates to the status screen', () => {
    fillForm();

    component.confirm();

    expect(create).toHaveBeenCalledOnceWith({
      sourceAccountNumber: '0000000001',
      destinationAccountNumber: '0000000002',
      amount: '1500.50',
      description: 'Alquiler'
    });
    expect(snackOpen).toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith(['/transfers', 'transfer-1']);
  });

  // AC-005-07
  it('confirm() never sends a second POST: not while in flight, nor after success before navigation resolves', fakeAsync(() => {
    const response$ = new Subject<HttpResponse<CreateTransferResponse>>();
    create.and.returnValue(response$);
    // Navigation stays pending, like a lazy chunk that is still loading.
    navigate.and.returnValue(new Promise<boolean>(() => {}));
    fillForm();

    component.confirm();
    component.confirm();
    expect(create).toHaveBeenCalledTimes(1);

    response$.next(new HttpResponse<CreateTransferResponse>({ status: 202, body: { id: 'transfer-1', status: 'PENDING' } }));
    response$.complete();
    fixture.detectChanges();
    component.confirm();

    expect(create).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/transfers', 'transfer-1']);
    expect(component.submitting()).toBeTrue();
  }));

  // AC-005-07
  it('the confirm button is disabled while the request is in flight and after success', () => {
    const response$ = new Subject<HttpResponse<CreateTransferResponse>>();
    create.and.returnValue(response$);
    navigate.and.returnValue(new Promise<boolean>(() => {}));
    fillForm();

    component.confirm();
    fixture.detectChanges();
    const confirmButton = () => fixture.debugElement.queryAll(By.css('.hb-confirmation .hb-step-actions button'))[1].nativeElement as HTMLButtonElement;
    expect(confirmButton().disabled).toBeTrue();

    response$.next(new HttpResponse<CreateTransferResponse>({ status: 202, body: { id: 'transfer-1', status: 'PENDING' } }));
    fixture.detectChanges();
    expect(confirmButton().disabled).toBeTrue();
  });

  // AC-005-07
  it('a 503 on the POST says the outcome is unknown, links to /transfers and re-enables the button', () => {
    create.and.returnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    fillForm();

    component.confirm();
    fixture.detectChanges();

    expect(component.submitting()).toBeFalse();
    expect(component.generalError()?.key).toBe('transfers.new.ambiguousSubmit');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('No pudimos confirmar si la transferencia se envió');
    const link = (fixture.nativeElement as HTMLElement).querySelector('a[href="/transfers"]');
    expect(link).not.toBeNull();
  });

  it('a network failure (status 0) is also treated as an unknown outcome', () => {
    create.and.returnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
    fillForm();

    component.confirm();

    expect(component.ambiguousSubmit()).toBeTrue();
  });

  // AC-005-07
  it('step 1: pressing Continuar sends nothing; only the confirm on step 2 POSTs', () => {
    fillForm();
    const next = fixture.debugElement.query(By.css('.hb-step-actions button[matStepperNext]')).nativeElement as HTMLButtonElement;

    next.click();
    fixture.detectChanges();

    expect(create).not.toHaveBeenCalled();
    const stepperCmp = fixture.debugElement.query(By.directive(MatStepper)).componentInstance as MatStepper;
    expect(stepperCmp.selectedIndex).toBe(1);

    const confirmButton = fixture.debugElement.queryAll(By.css('.hb-confirmation .hb-step-actions button'))[1].nativeElement as HTMLButtonElement;
    confirmButton.click();

    expect(create).toHaveBeenCalledTimes(1);
  });

  // AC-005-07
  it('confirm() with an invalid form never fails silently', () => {
    component.confirm();

    expect(create).not.toHaveBeenCalled();
    expect(component.generalError()?.key).toBe('transfers.new.incomplete');
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Revisá los datos');
  });

  describe('server and client rejections', () => {
    function problem(status: number, errorCode: string): HttpErrorResponse {
      const body: ProblemDetail = { type: 'about:blank', title: 'x', status, detail: 'x', errorCode } as ProblemDetail;
      return new HttpErrorResponse({ status, error: body });
    }

    function stepper(): MatStepper {
      return fixture.debugElement.query(By.directive(MatStepper)).componentInstance as MatStepper;
    }

    function goToConfirmation(): void {
      stepper().selectedIndex = 1;
      fixture.detectChanges();
    }

    function destinationControl() {
      return component.form.controls.destinationAccountNumber;
    }

    // AC-005-05
    it('rejects a destination equal to the source on the client', () => {
      fillForm();
      destinationControl().setValue(SOURCE.accountNumber);

      expect(destinationControl().errors?.['sameAccount']).toBeTrue();
      expect(component.isStepOneValid()).toBeFalse();
    });

    it('re-evaluates the same-account rule when the source changes', () => {
      fillForm();
      component.form.controls.sourceAccountNumber.setValue('0000000002');

      expect(destinationControl().errors?.['sameAccount']).toBeTrue();
    });

    it('shows the same-account message next to the destination field', () => {
      fillForm();
      destinationControl().setValue(SOURCE.accountNumber);
      destinationControl().markAsTouched();
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).textContent).toContain('La cuenta destino no puede ser la misma que la de origen.');
    });

    // AC-005-05
    it('404 destination: flags the field, shows a visible alert and returns to step 1 with the field usable', fakeAsync(() => {
      create.and.returnValue(throwError(() => problem(404, 'DESTINATION_NOT_FOUND')));
      fillForm();
      goToConfirmation();

      component.confirm();
      fixture.detectChanges();
      tick();

      expect(destinationControl().errors?.['server']).toBe('errors.DESTINATION_NOT_FOUND');
      expect(destinationControl().touched).toBeTrue();
      expect(component.generalError()).toEqual({ key: 'errors.DESTINATION_NOT_FOUND' });
      expect(stepper().selectedIndex).toBe(0);
      expect(component.submitting()).toBeFalse();
    }));

    // AC-005-05
    it('server SAME_ACCOUNT is surfaced on the destination field', fakeAsync(() => {
      create.and.returnValue(throwError(() => problem(422, 'SAME_ACCOUNT')));
      fillForm();
      goToConfirmation();

      component.confirm();
      fixture.detectChanges();
      tick();

      expect(destinationControl().errors?.['server']).toBe('errors.SAME_ACCOUNT');
      expect(stepper().selectedIndex).toBe(0);
    }));

    // AC-005-05
    it('a backend error on the amount is shown with our own message and focuses the amount field', fakeAsync(() => {
      const body = { type: 'about:blank', title: 'x', status: 400, detail: 'x', errorCode: 'VALIDATION_ERROR', errors: [{ field: 'amount', message: 'must be greater than 0' }] } as ProblemDetail;
      create.and.returnValue(throwError(() => new HttpErrorResponse({ status: 400, error: body })));
      fillForm();
      goToConfirmation();
      tick(1000);

      component.confirm();
      fixture.detectChanges();
      tick(1000);
      fixture.detectChanges();

      // The backend text is never shown: only our key for the field (translated in the template).
      expect(component.form.controls.amount.errors?.['server']).toBe('errors.field.amount');
      const input = fixture.debugElement.query(By.css('input[formControlName="amount"]')).nativeElement as HTMLInputElement;
      expect(document.activeElement).toBe(input);
    }));

    it('server error clears as soon as the destination value is edited', fakeAsync(() => {
      create.and.returnValue(throwError(() => problem(404, 'DESTINATION_NOT_FOUND')));
      fillForm();
      goToConfirmation();
      component.confirm();
      tick();
      expect(component.isStepOneValid()).toBeFalse();

      destinationControl().setValue('0000000003');

      expect(destinationControl().errors).toBeNull();
      expect(component.generalError()).toBeNull();
      expect(component.isStepOneValid()).toBeTrue();
    }));

    it('generic error stays on step 2 inside a role=alert region', fakeAsync(() => {
      create.and.returnValue(throwError(() => problem(500, 'SOMETHING_ELSE')));
      fillForm();
      goToConfirmation();

      component.confirm();
      fixture.detectChanges();
      tick();

      expect(stepper().selectedIndex).toBe(1);
      const alert = (fixture.nativeElement as HTMLElement).querySelector('.hb-confirmation [role="alert"]');
      expect(alert?.textContent).toContain('Ocurrió un error inesperado');
    }));

    // AC-005-09
    it('after a 404 destination, focuses the destination field once step 1 is visible and explains why in step 1', fakeAsync(() => {
      create.and.returnValue(throwError(() => problem(404, 'DESTINATION_NOT_FOUND')));
      fillForm();
      goToConfirmation();
      tick(1000);

      component.confirm();
      fixture.detectChanges();
      tick(1000);
      fixture.detectChanges();

      const input = fixture.debugElement.query(By.css('input[formControlName="destinationAccountNumber"]')).nativeElement as HTMLInputElement;
      expect(document.activeElement).toBe(input);
      expect(component.returnReason()).toEqual({ key: 'errors.DESTINATION_NOT_FOUND' });
      const alert = (fixture.nativeElement as HTMLElement).querySelector('.hb-transfer-form [role="alert"]');
      expect(alert?.textContent).toContain('No encontramos la cuenta de destino.');
      const fieldError = (fixture.nativeElement as HTMLElement).querySelector('mat-error');
      expect(fieldError?.textContent).toContain('No encontramos la cuenta de destino.');
    }));

    // AC-005-09
    it('after ACCOUNT_NOT_FOUND on the source, focuses the source select', fakeAsync(() => {
      create.and.returnValue(throwError(() => problem(404, 'ACCOUNT_NOT_FOUND')));
      fillForm();
      goToConfirmation();
      tick(1000);

      component.confirm();
      fixture.detectChanges();
      tick(1000);

      const select = (fixture.nativeElement as HTMLElement).querySelector('mat-select');
      expect(document.activeElement).toBe(select);
      expect(component.returnReason()).toBeTruthy();
    }));

    it('the step 1 alert disappears as soon as the user edits the form', fakeAsync(() => {
      create.and.returnValue(throwError(() => problem(404, 'DESTINATION_NOT_FOUND')));
      fillForm();
      goToConfirmation();
      tick(1000);
      component.confirm();
      fixture.detectChanges();
      tick(1000);

      destinationControl().setValue('0000000003');
      fixture.detectChanges();

      expect(component.returnReason()).toBeNull();
      expect((fixture.nativeElement as HTMLElement).querySelector('.hb-transfer-form [role="alert"]')).toBeNull();
    }));

    // AC-005-09
    it('moving to the confirmation step focuses its heading', fakeAsync(() => {
      fillForm();
      goToConfirmation();
      tick(1000);

      const heading = (fixture.nativeElement as HTMLElement).querySelector('.hb-confirmation h2');
      expect(document.activeElement).toBe(heading);
    }));

    it('strips whitespace from a pasted grouped destination number', () => {
      fillForm();
      const input = fixture.debugElement.query(By.css('input[formControlName="destinationAccountNumber"]')).nativeElement as HTMLInputElement;

      input.value = '3644 853 290';
      input.dispatchEvent(new Event('input'));

      expect(destinationControl().value).toBe('3644853290');
      expect(input.value).toBe('3644853290');
      expect(destinationControl().valid).toBeTrue();
    });
  });
});
