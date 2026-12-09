import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { MatSnackBar } from '@angular/material/snack-bar';
import { By } from '@angular/platform-browser';
import { MatStepper } from '@angular/material/stepper';
import { of, throwError } from 'rxjs';
import { fakeAsync, tick } from '@angular/core/testing';
import { AccountResponse, CreateTransferResponse, ProblemDetail } from '../../../../core/api/models';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { TransfersService } from '../../services/transfers.service';
import { NewTransferComponent, isFocusableNow } from './new-transfer.component';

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

  it('confirm() ignores a second call while a request is in flight (no double submit)', () => {
    fillForm();
    component.submitting.set(true);

    component.confirm();

    expect(create).not.toHaveBeenCalled();
  });

  it('confirm() with an invalid form never fails silently', () => {
    component.confirm();

    expect(create).not.toHaveBeenCalled();
    expect(component.generalError()).toContain('Revisá los datos');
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

    it('404 destination: flags the field, shows a visible alert and returns to step 1 with the field usable', fakeAsync(() => {
      create.and.returnValue(throwError(() => problem(404, 'DESTINATION_NOT_FOUND')));
      fillForm();
      goToConfirmation();

      component.confirm();
      fixture.detectChanges();
      tick();

      expect(destinationControl().errors?.['server']).toBe('No encontramos la cuenta de destino.');
      expect(destinationControl().touched).toBeTrue();
      expect(component.generalError()).toBe('No encontramos la cuenta de destino.');
      expect(stepper().selectedIndex).toBe(0);
      expect(component.submitting()).toBeFalse();
    }));

    it('server SAME_ACCOUNT is surfaced on the destination field', fakeAsync(() => {
      create.and.returnValue(throwError(() => problem(422, 'SAME_ACCOUNT')));
      fillForm();
      goToConfirmation();

      component.confirm();
      fixture.detectChanges();
      tick();

      expect(destinationControl().errors?.['server']).toContain('no pueden ser la misma');
      expect(stepper().selectedIndex).toBe(0);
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
      expect(component.returnReason()).toBe('No encontramos la cuenta de destino.');
      const alert = (fixture.nativeElement as HTMLElement).querySelector('.hb-transfer-form [role="alert"]');
      expect(alert?.textContent).toContain('No encontramos la cuenta de destino.');
      const fieldError = (fixture.nativeElement as HTMLElement).querySelector('mat-error');
      expect(fieldError?.textContent).toContain('No encontramos la cuenta de destino.');
    }));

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
