import { HttpErrorResponse } from '@angular/common/http';
import { ApplicationRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { AccountResponse } from '../../../../core/api/models';
import { AccountsService } from '../../services/accounts.service';
import { AccountListComponent } from './account-list.component';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';

const SAVINGS: AccountResponse = {
  accountNumber: '0000000001',
  type: 'CAJA_AHORRO',
  currency: 'ARS',
  balance: '2000.00',
  status: 'ACTIVE',
  openedAt: '2026-01-01T00:00:00Z'
};

const CHECKING_USD: AccountResponse = { ...SAVINGS, accountNumber: '0000000002', type: 'CUENTA_CORRIENTE', currency: 'USD', balance: '0.00' };

describe('AccountListComponent + OpenAccountDialog', () => {
  let fixture: ComponentFixture<AccountListComponent>;
  let accounts: { list: jasmine.Spy; open: jasmine.Spy };

  function setup(): void {
    TestBed.configureTestingModule({
      imports: [AccountListComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: AccountsService, useValue: accounts },
        { provide: MatSnackBar, useValue: { open: jasmine.createSpy('open') } }
      ]
    });
    fixture = TestBed.createComponent(AccountListComponent);
    fixture.detectChanges();
  }

  function text(): string {
    return ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\u00A0/g, ' ');
  }

  function click(label: string, container: ParentNode): void {
    const target = Array.from(container.querySelectorAll('button')).find((b) => (b.textContent ?? '').trim().includes(label));
    expect(target).withContext(`button "${label}"`).toBeDefined();
    target!.click();
    TestBed.inject(ApplicationRef).tick();
  }

  beforeEach(() => {
    accounts = {
      list: jasmine.createSpy('list').and.returnValue(of([SAVINGS])),
      open: jasmine.createSpy('open').and.returnValue(of(CHECKING_USD))
    };
  });

  afterEach(() => TestBed.inject(MatDialog).closeAll());

  // AC-005-03
  it('opening an account adds it to the list without reloading the page', async () => {
    setup();
    expect(accounts.list).toHaveBeenCalledTimes(1);

    click('Abrir cuenta', fixture.nativeElement as HTMLElement);
    click('Abrir cuenta', document.querySelector('mat-dialog-container')!);
    await fixture.whenStable();
    TestBed.inject(ApplicationRef).tick();
    fixture.detectChanges();

    expect(accounts.open).toHaveBeenCalledOnceWith({ type: 'CAJA_AHORRO', currency: 'ARS' });
    expect(accounts.list).toHaveBeenCalledTimes(1);
    expect(text()).toContain('US$ 0,00');
    expect(document.querySelector('mat-dialog-container')).toBeNull();
  });

  // AC-005-07
  it('the open-account dialog cannot be closed or submitted twice while the request is in flight', () => {
    const response$ = new Subject<AccountResponse>();
    accounts.open.and.returnValue(response$);
    setup();

    click('Abrir cuenta', fixture.nativeElement as HTMLElement);
    const dialog = document.querySelector('mat-dialog-container')!;
    const submitButton = dialog.querySelector('mat-dialog-actions button:last-child') as HTMLButtonElement;
    submitButton.click();
    submitButton.click();
    TestBed.inject(ApplicationRef).tick();

    expect(accounts.open).toHaveBeenCalledTimes(1);
    const ref = TestBed.inject(MatDialog).openDialogs[0];
    expect(ref.disableClose).toBeTrue();
  });

  // AC-005-10
  it('shows an empty state when there are no accounts', () => {
    accounts.list.and.returnValue(of([]));
    setup();

    expect(text()).toContain('Todavía no tenés cuentas.');
  });

  // AC-005-10
  it('shows an error state with retry when loading fails', () => {
    accounts.list.and.returnValue(throwError(() => new HttpErrorResponse({
      status: 503,
      error: { type: 'x', title: 'x', status: 503, detail: 'x', errorCode: 'SERVICE_UNAVAILABLE' }
    })));
    setup();

    expect(text()).toContain('El servicio no está disponible');
    expect(text()).toContain('Reintentar');
  });
});
