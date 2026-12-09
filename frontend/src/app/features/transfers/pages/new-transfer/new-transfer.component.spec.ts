import { HttpResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { MatSnackBar } from '@angular/material/snack-bar';
import { of } from 'rxjs';
import { AccountResponse, CreateTransferResponse } from '../../../../core/api/models';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { TransfersService } from '../../services/transfers.service';
import { NewTransferComponent } from './new-transfer.component';

const SOURCE: AccountResponse = {
  accountNumber: '0000000001',
  type: 'CAJA_AHORRO',
  currency: 'ARS',
  balance: '2000.00',
  status: 'ACTIVE',
  openedAt: '2026-01-01T00:00:00Z'
};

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
    expect(component.confirmLabel()).toBe('Transferir $ 1.500,50');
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
    expect(text).toContain('$ 1.500,50');
    expect(text).toContain('Transferir $ 1.500,50');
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
});
