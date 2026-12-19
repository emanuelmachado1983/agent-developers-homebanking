import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { pageOf, purchaseItem, statement } from '../../../../testing/card-fixtures';
import { provideI18nTesting } from '../../../../testing/i18n-testing';
import { problem } from '../../../../testing/loan-fixtures';
import { CardsService } from '../services/cards.service';
import { CardPurchasesTabComponent } from './purchases-tab.component';
import { CardStatementsTabComponent } from './statements-tab.component';

describe('card lists', () => {
  let service: { purchases: jasmine.Spy; statements: jasmine.Spy };

  function setup(): void {
    service = { purchases: jasmine.createSpy('purchases'), statements: jasmine.createSpy('statements') };
    TestBed.configureTestingModule({
      imports: [NoopAnimationsModule],
      providers: [provideI18nTesting('es'), provideRouter([]), { provide: CardsService, useValue: service }]
    });
  }

  function text(fixture: ComponentFixture<unknown>): string {
    return ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' ');
  }

  describe('purchases', () => {
    beforeEach(setup);

    // AC-017-07
    it('renders each purchase: merchant, category, amount, installments and billed progress', () => {
      service.purchases.and.returnValue(
        of(
          pageOf([
            purchaseItem({ billedInstallments: 1 }),
            purchaseItem({ id: 'pu-2', merchantName: 'Casa Bistro', merchantCategory: 'RESTAURANT', amount: '250.00', installments: 1, installmentRows: [{ number: 1, amount: '250.00', statementNumber: null }], billedInstallments: 0 })
          ])
        )
      );
      const fixture = TestBed.createComponent(CardPurchasesTabComponent);
      fixture.detectChanges();

      const rows = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('tr.mat-mdc-row')).map((r) => (r.textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' '));
      expect(rows.length).toBe(2);
      expect(rows[0]).toContain('Urban Market');
      expect(rows[0]).toContain('Supermercado');
      expect(rows[0]).toContain('$ 1.000,00');
      expect(rows[0]).toContain('3 cuotas de $ 333,33');
      expect(rows[0]).toContain('1/3 facturadas');
      expect(rows[1]).toContain('Casa Bistro');
      expect(rows[1]).toContain('Restaurantes');
      expect(rows[1]).toContain('1 pago');
      expect(rows[1]).toContain('0/1 facturadas');
      expect((fixture.nativeElement as HTMLElement).querySelectorAll('.hb-purchase-card').length).toBe(2);
      expect(service.purchases).toHaveBeenCalledOnceWith(0, 20);
    });

    // AC-017-07
    it('paginates: changing the page asks the API for it', () => {
      service.purchases.and.returnValue(of(pageOf([purchaseItem()], { totalElements: 45, totalPages: 3 })));
      const fixture = TestBed.createComponent(CardPurchasesTabComponent);
      fixture.detectChanges();

      fixture.componentInstance.onPageChange({ pageIndex: 1, pageSize: 20, length: 45, previousPageIndex: 0 });
      expect(service.purchases).toHaveBeenCalledWith(1, 20);
      fixture.componentInstance.onPageChange({ pageIndex: 0, pageSize: 50, length: 45, previousPageIndex: 1 });
      expect(service.purchases).toHaveBeenCalledWith(0, 50);
      expect(fixture.componentInstance.pageSizeOptions).toEqual([20, 50, 100]);
    });

    // AC-017-11
    it('empty: message and "Nueva compra"; disabled with the reason when blocked', () => {
      service.purchases.and.returnValue(of(pageOf([])));
      const fixture = TestBed.createComponent(CardPurchasesTabComponent);
      fixture.detectChanges();
      expect(text(fixture)).toContain('Todavía no hiciste compras');
      expect((fixture.nativeElement as HTMLElement).querySelector('a[href="/cards/purchases/new"]')).not.toBeNull();

      const blocked = TestBed.createComponent(CardPurchasesTabComponent);
      blocked.componentRef.setInput('blocked', true);
      blocked.detectChanges();
      expect((blocked.nativeElement as HTMLElement).querySelector('a[href="/cards/purchases/new"]')).toBeNull();
      expect((blocked.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button[disabled]')).not.toBeNull();
      expect(text(blocked)).toContain('Bloqueada hasta que pagues el mínimo');
    });

    // AC-017-11
    it('error: readable message and retry', () => {
      service.purchases.and.returnValue(throwError(() => problem(500, 'INTERNAL_ERROR')));
      const fixture = TestBed.createComponent(CardPurchasesTabComponent);
      fixture.detectChanges();
      expect((fixture.nativeElement as HTMLElement).querySelector('app-error-state')).not.toBeNull();

      service.purchases.and.returnValue(of(pageOf([purchaseItem()])));
      Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).find((b) => b.textContent?.includes('Reintentar'))!.click();
      fixture.detectChanges();
      expect((fixture.nativeElement as HTMLElement).querySelector('table')).not.toBeNull();
    });
  });

  describe('statements', () => {
    beforeEach(setup);

    // AC-017-07
    it('renders each statement with a link to its detail', () => {
      service.statements.and.returnValue(of(pageOf([statement({ number: 2 }), statement({ number: 1, totalBalance: '11500.00', minimumPayment: '2300.00' })])));
      const fixture = TestBed.createComponent(CardStatementsTabComponent);
      fixture.detectChanges();

      const rows = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('tr.mat-mdc-row')).map((r) => (r.textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' '));
      expect(rows.length).toBe(2);
      expect(rows[0]).toContain('Resumen 2');
      expect(rows[0]).toContain('$ 16.933,33');
      expect(rows[0]).toContain('$ 3.386,67');
      expect(rows[1]).toContain('$ 11.500,00');
      const links = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('table a')).map((a) => a.getAttribute('href'));
      expect(links).toEqual(['/cards/statements/2', '/cards/statements/1']);
      expect(service.statements).toHaveBeenCalledOnceWith(0, 20);
    });

    // AC-017-07
    it('paginates', () => {
      service.statements.and.returnValue(of(pageOf([statement()], { totalElements: 30, totalPages: 2 })));
      const fixture = TestBed.createComponent(CardStatementsTabComponent);
      fixture.detectChanges();
      fixture.componentInstance.onPageChange({ pageIndex: 1, pageSize: 20, length: 30, previousPageIndex: 0 });
      expect(service.statements).toHaveBeenCalledWith(1, 20);
    });

    // AC-017-11
    it('empty and error states', () => {
      service.statements.and.returnValue(of(pageOf([])));
      const empty = TestBed.createComponent(CardStatementsTabComponent);
      empty.componentRef.setInput('nextClosingAt', '2099-01-09T12:00:00Z');
      empty.detectChanges();
      expect(text(empty)).toContain('Todavía no cerró ningún resumen');
      expect(text(empty)).toMatch(/Próximo cierre: \d{2}\/\d{2}\/2099/);

      service.statements.and.returnValue(throwError(() => problem(500, 'INTERNAL_ERROR')));
      const failed = TestBed.createComponent(CardStatementsTabComponent);
      failed.detectChanges();
      expect((failed.nativeElement as HTMLElement).querySelector('app-error-state')).not.toBeNull();
    });
  });
});
