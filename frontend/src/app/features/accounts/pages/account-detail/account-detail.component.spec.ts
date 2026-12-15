import { HttpErrorResponse } from '@angular/common/http';
import { ApplicationRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { AccountResponse, LedgerEntryResponse, Page } from '../../../../core/api/models';
import { AccountsService } from '../../services/accounts.service';
import { AccountDetailComponent } from './account-detail.component';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';

const ACCOUNT: AccountResponse = {
  accountNumber: '0000000001',
  type: 'CAJA_AHORRO',
  currency: 'ARS',
  balance: '2000.00',
  status: 'ACTIVE',
  openedAt: '2026-01-01T00:00:00Z'
};

function entry(entryType: LedgerEntryResponse['entryType'], amount: string, balanceAfter: string): LedgerEntryResponse {
  return { id: 'e-' + entryType, entryType, amount, balanceAfter, description: null, reference: null, recordedAt: '2026-01-02T10:00:00Z' };
}

function page(content: LedgerEntryResponse[]): Page<LedgerEntryResponse> {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

describe('AccountDetailComponent', () => {
  let fixture: ComponentFixture<AccountDetailComponent>;
  let accounts: { get: jasmine.Spy; entries: jasmine.Spy; deposit: jasmine.Spy; withdraw: jasmine.Spy };

  function setup(): void {
    TestBed.configureTestingModule({
      imports: [AccountDetailComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ number: ACCOUNT.accountNumber }) } } },
        { provide: AccountsService, useValue: accounts },
        { provide: MatSnackBar, useValue: { open: jasmine.createSpy('open') } }
      ]
    });
    fixture = TestBed.createComponent(AccountDetailComponent);
    fixture.detectChanges();
  }

  function text(): string {
    return ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\u00A0/g, ' ');
  }

  function clickButton(label: string, container: ParentNode = fixture.nativeElement as HTMLElement): void {
    const target = Array.from(container.querySelectorAll('button')).find((b) => (b.textContent ?? '').replace(/\u00A0/g, ' ').includes(label));
    expect(target).withContext(`button "${label}"`).toBeDefined();
    target!.click();
    TestBed.inject(ApplicationRef).tick();
  }

  function typeAmount(value: string): void {
    const input = document.querySelector('mat-dialog-container input[formControlName="amount"]') as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    TestBed.inject(ApplicationRef).tick();
  }

  beforeEach(() => {
    accounts = {
      get: jasmine.createSpy('get').and.returnValue(of(ACCOUNT)),
      entries: jasmine.createSpy('entries').and.returnValue(of(page([entry('DEPOSIT', '2000.00', '2000.00')]))),
      deposit: jasmine.createSpy('deposit').and.returnValue(of(entry('DEPOSIT', '100.00', '2100.00'))),
      withdraw: jasmine.createSpy('withdraw').and.returnValue(of(entry('WITHDRAWAL', '500.00', '1500.00')))
    };
  });

  afterEach(() => {
    TestBed.inject(MatDialog).closeAll();
  });

  // AC-007-07
  it('links to the unified statement filtered by this account', () => {
    setup();

    const link = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('a')).find((a) =>
      (a.textContent ?? '').includes('Ver todos los movimientos')
    );
    expect(link?.getAttribute('href')).toBe(`/movements?account=${ACCOUNT.accountNumber}`);
  });

  // AC-011-07
  it('has a secondary action to constitute a fixed deposit from this account', () => {
    setup();

    const action = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('a')).find((a) =>
      (a.textContent ?? '').includes('Constituir plazo fijo')
    );
    expect(action?.getAttribute('href')).toBe(`/fixed-deposits/new?account=${ACCOUNT.accountNumber}`);
  });

  // AC-013-06
  it('has a secondary action to pay a bill from this account', () => {
    setup();

    const action = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('a')).find((a) =>
      (a.textContent ?? '').includes('Pagar un servicio')
    );
    expect(action?.getAttribute('href')).toBe(`/payments/new?account=${ACCOUNT.accountNumber}`);
  });

  // AC-015-07
  it('has a secondary action to take a loan from an ARS account', () => {
    setup();

    const action = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('a')).find((a) =>
      (a.textContent ?? '').includes('Pedir un préstamo')
    );
    expect(action?.getAttribute('href')).toBe(`/loans/new?account=${ACCOUNT.accountNumber}`);
  });

  // AC-015-07
  it('does not offer a loan from a USD account', () => {
    accounts.get.and.returnValue(of({ ...ACCOUNT, currency: 'USD' }));
    setup();

    const hasLoan = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('a')).some((a) =>
      (a.textContent ?? '').includes('Pedir un préstamo')
    );
    expect(hasLoan).toBeFalse();
  });

  // AC-015-07
  it('shows the loan disbursement and installment labels and the backend description as is', () => {
    accounts.entries.and.returnValue(
      of(
        page([
          { ...entry('LOAN_DISBURSEMENT', '10000.00', '12000.00'), description: 'Loan disbursement' },
          { ...entry('LOAN_INSTALLMENT', '1850.50', '10149.50'), id: 'e-2', description: 'Loan installment 1 of 6' }
        ])
      )
    );
    setup();

    const t = text();
    expect(t).toContain('Acreditación de préstamo');
    expect(t).toContain('Cuota de préstamo');
    expect(t).toContain('Loan disbursement');
    expect(t).toContain('Loan installment 1 of 6');
  });

  // AC-005-03
  it('a deposit updates the balance shown and reloads the movements without reloading the page', async () => {
    setup();
    expect(text()).toContain('$ 2.000,00');

    clickButton('Depositar');
    typeAmount('100');
    clickButton('Depositar $ 100,00', document.querySelector('mat-dialog-container')!);
    await fixture.whenStable();
    TestBed.inject(ApplicationRef).tick();
    fixture.detectChanges();

    expect(accounts.deposit).toHaveBeenCalledOnceWith('0000000001', { amount: '100.00', description: undefined });
    expect(accounts.entries).toHaveBeenCalledTimes(2);
    expect(text()).toContain('$ 2.100,00');
    expect(document.querySelector('mat-dialog-container')).toBeNull();
  });

  // AC-005-03
  it('a withdrawal updates the balance shown without reloading the page', async () => {
    setup();

    clickButton('Retirar');
    typeAmount('500');
    clickButton('Retirar $ 500,00', document.querySelector('mat-dialog-container')!);
    await fixture.whenStable();
    TestBed.inject(ApplicationRef).tick();
    fixture.detectChanges();

    expect(accounts.withdraw).toHaveBeenCalledOnceWith('0000000001', { amount: '500.00', description: undefined });
    expect(text()).toContain('$ 1.500,00');
  });

  // AC-005-05
  it('a backend field error in the dialog is shown in Spanish next to the amount and the dialog stays open', async () => {
    accounts.deposit.and.returnValue(throwError(() => new HttpErrorResponse({
      status: 400,
      error: { type: 'x', title: 'x', status: 400, detail: 'x', errorCode: 'VALIDATION_ERROR', errors: [{ field: 'amount', message: 'must be greater than 0' }] }
    })));
    setup();

    clickButton('Depositar');
    typeAmount('100');
    clickButton('Depositar $ 100,00', document.querySelector('mat-dialog-container')!);
    await fixture.whenStable();
    TestBed.inject(ApplicationRef).tick();
    fixture.detectChanges();

    const dialog = document.querySelector('mat-dialog-container') as HTMLElement;
    expect(dialog).not.toBeNull();
    expect(dialog.querySelector('mat-error')?.textContent).toContain('monto');
    expect(dialog.textContent).not.toContain('must be greater');
    expect(text()).toContain('$ 2.000,00');
  });

  // AC-005-10
  it('shows an empty state when the account has no movements', () => {
    accounts.entries.and.returnValue(of(page([])));
    setup();

    expect(text()).toContain('Todavía no tenés movimientos');
  });

  // AC-005-10
  it('shows an error state with retry when the account cannot be loaded', () => {
    accounts.get.and.returnValue(throwError(() => new HttpErrorResponse({
      status: 404,
      error: { type: 'x', title: 'x', status: 404, detail: 'x', errorCode: 'ACCOUNT_NOT_FOUND' }
    })));
    setup();

    expect(text()).toContain('No encontramos esa cuenta.');
    expect(text()).toContain('Reintentar');
  });
});
