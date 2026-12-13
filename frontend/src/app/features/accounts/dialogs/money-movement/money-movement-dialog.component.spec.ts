import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';
import { AccountResponse } from '../../../../core/api/models';
import { LanguageService } from '../../../../core/i18n/language.service';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { AccountsService } from '../../services/accounts.service';
import { MoneyMovementDialogComponent } from './money-movement-dialog.component';

const ACCOUNT: AccountResponse = {
  accountNumber: '0000000001',
  type: 'CAJA_AHORRO',
  currency: 'ARS',
  balance: '2000.00',
  status: 'ACTIVE',
  openedAt: '2026-01-01T00:00:00Z'
};

describe('MoneyMovementDialogComponent', () => {
  let fixture: ComponentFixture<MoneyMovementDialogComponent>;
  let component: MoneyMovementDialogComponent;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [MoneyMovementDialogComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        { provide: MAT_DIALOG_DATA, useValue: { account: ACCOUNT, kind: 'deposit' } },
        { provide: MatDialogRef, useValue: { close: jasmine.createSpy('close'), disableClose: false } },
        { provide: AccountsService, useValue: {} }
      ]
    });
    fixture = TestBed.createComponent(MoneyMovementDialogComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  async function switchTo(language: 'en' | 'es'): Promise<void> {
    TestBed.inject(LanguageService).set(language);
    await fixture.whenStable();
    fixture.detectChanges();
  }

  // AC-009-03, AC-009-07
  it('converts a valid ES amount to the English separator and keeps the button text', async () => {
    component.form.controls.amount.setValue('100,5');
    fixture.detectChanges();
    expect(component.confirmLabel()).toContain('$ 100,50');

    await switchTo('en');

    expect(component.form.controls.amount.value).toBe('100.5');
    expect(component.form.controls.amount.valid).toBeTrue();
    expect(component.confirmLabel()).toContain('ARS 100.50');
  });

  // AC-009-03, AC-009-07
  it('converts a valid EN amount to the Spanish separator', async () => {
    await switchTo('en');
    component.form.controls.amount.setValue('100.5');

    await switchTo('es');

    expect(component.form.controls.amount.value).toBe('100,5');
    expect(component.form.controls.amount.valid).toBeTrue();
    expect(component.confirmLabel()).toContain('$ 100,50');
  });

  // AC-009-03
  it('leaves an invalid amount untouched on a language change', async () => {
    component.form.controls.amount.setValue('1.5.0');

    await switchTo('en');

    expect(component.form.controls.amount.value).toBe('1.5.0');
    expect(component.form.controls.amount.errors).toEqual({ amountFormat: true });
  });
});
