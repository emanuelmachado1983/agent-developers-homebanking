import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Subject, of, throwError } from 'rxjs';
import { CardResponse } from '../../../../core/api/models';
import { card, lastStatement, pageOf } from '../../../../../testing/card-fixtures';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { problem } from '../../../../../testing/loan-fixtures';
import { CardsService } from '../../services/cards.service';
import { CardHomeComponent } from './card-home.component';

describe('CardHomeComponent', () => {
  let harness: RouterTestingHarness;
  let service: { loadCard: jasmine.Spy; requestCard: jasmine.Spy; purchases: jasmine.Spy; statements: jasmine.Spy };

  async function open(url = '/cards'): Promise<HTMLElement> {
    harness ??= await RouterTestingHarness.create();
    await harness.navigateByUrl(url, CardHomeComponent);
    await settle();
    return root();
  }

  async function settle(): Promise<void> {
    await harness.fixture.whenStable();
    TestBed.inject(ApplicationRef).tick();
    harness.detectChanges();
  }

  function root(): HTMLElement {
    return harness.routeNativeElement as HTMLElement;
  }

  /** Text without any whitespace: labels and values are separate elements, so spaces are not reliable. */
  function text(): string {
    return (root().textContent ?? '').replace(/\s+/g, '');
  }

  function has(expected: string): boolean {
    return text().includes(expected.replace(/\s+/g, ''));
  }

  function buttonByText(label: string): HTMLButtonElement | undefined {
    return Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes(label));
  }

  function linkByText(label: string): HTMLAnchorElement | undefined {
    return Array.from(root().querySelectorAll('a')).find((a) => (a.textContent ?? '').includes(label));
  }

  beforeEach(() => {
    harness = undefined as unknown as RouterTestingHarness;
    service = {
      loadCard: jasmine.createSpy('loadCard').and.returnValue(of(card())),
      requestCard: jasmine.createSpy('requestCard').and.returnValue(of(card())),
      purchases: jasmine.createSpy('purchases').and.returnValue(of(pageOf([]))),
      statements: jasmine.createSpy('statements').and.returnValue(of(pageOf([])))
    };
    TestBed.configureTestingModule({
      imports: [NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([{ path: 'cards', component: CardHomeComponent }]),
        { provide: CardsService, useValue: service }
      ]
    });
  });

  describe('request page', () => {
    beforeEach(() => service.loadCard.and.returnValue(of(null)));

    // AC-017-02
    it('explains the card and offers "Pedir mi tarjeta" without announcing a limit', async () => {
      await open();
      expect(has('Tarjeta de crédito en pesos, sin costo de emisión, aprobada al instante')).toBeTrue();
      expect(buttonByText('Pedir mi tarjeta')).toBeDefined();
      expect(root().querySelector('app-card-visual')).toBeNull();
    });

    // AC-017-02
    it('on 201 shows the card home', async () => {
      await open();
      buttonByText('Pedir mi tarjeta')!.click();
      await settle();

      expect(service.requestCard).toHaveBeenCalledTimes(1);
      expect(root().querySelector('app-card-visual')).not.toBeNull();
    });

    it('is disabled while in flight: no double submit', async () => {
      const pending = new Subject<CardResponse>();
      service.requestCard.and.returnValue(pending);
      await open();
      const button = buttonByText('Pedir mi tarjeta')!;
      button.click();
      await settle();
      expect(root().querySelector<HTMLButtonElement>('.hb-request button')!.disabled).toBeTrue();
      root().querySelector<HTMLButtonElement>('.hb-request button')!.click();
      expect(service.requestCard).toHaveBeenCalledTimes(1);
    });

    // AC-017-02
    it('ARS_ACCOUNT_REQUIRED shows the message inline with a link to the accounts', async () => {
      service.requestCard.and.returnValue(throwError(() => problem(422, 'ARS_ACCOUNT_REQUIRED')));
      await open();
      buttonByText('Pedir mi tarjeta')!.click();
      await settle();

      expect(has('Necesitás una cuenta en pesos para pedir la tarjeta')).toBeTrue();
      expect(linkByText('Ir a mis cuentas')!.getAttribute('href')).toBe('/accounts');
      expect(root().querySelector('app-card-visual')).toBeNull();
    });

    // AC-017-02
    it('409 CARD_ALREADY_EXISTS reloads and shows the card home', async () => {
      service.requestCard.and.returnValue(throwError(() => problem(409, 'CARD_ALREADY_EXISTS')));
      await open();
      service.loadCard.and.returnValue(of(card()));
      buttonByText('Pedir mi tarjeta')!.click();
      await settle();

      expect(service.loadCard).toHaveBeenCalledTimes(2);
      expect(root().querySelector('app-card-visual')).not.toBeNull();
    });
  });

  describe('home', () => {
    // AC-017-03
    it('draws the card with an accessible name, the masked number and the status', async () => {
      await open();
      const visual = root().querySelector('app-card-visual .hb-card-visual')!;
      expect(visual.getAttribute('aria-label')).toBe('Tarjeta de crédito terminada en 1234, Activa');
      expect(visual.textContent).toContain('•••• 1234');
      expect(visual.textContent).toContain('Crédito');
      expect(visual.textContent).toContain('ARS');
      expect(visual.textContent).toContain('Activa');
      expect(visual.querySelectorAll('[aria-hidden="true"]').length).toBeGreaterThan(0);
    });

    // AC-017-03
    it('shows the figures of the card as the API sends them', async () => {
      await open();
      expect(has('Límite de crédito $ 500.000,00')).toBeTrue();
      expect(has('Crédito disponible $ 468.500,00')).toBeTrue();
      expect(has('Deuda total $ 31.500,00')).toBeTrue();
      expect(has('Cuotas a facturar $ 20.000,00')).toBeTrue();
      expect(has('Próximo cierre')).toBeTrue();
    });

    // AC-017-03
    it('without a statement says when the first one closes and has no "Pagar"', async () => {
      await open();
      expect(text()).toMatch(/Tuprimerresumencierrael\d{2}\/\d{2}\/\d{4}/);
      expect(linkByText('Pagar')).toBeUndefined();
      expect(linkByText('Ver resumen')).toBeUndefined();
    });

    // AC-017-03
    it('shows the last statement with its numbers and a link to the detail', async () => {
      service.loadCard.and.returnValue(of(card({ lastStatement: lastStatement({ paidSinceClosing: '1000.00', outstanding: '10500.00' }) })));
      await open();

      expect(has('Resumen 2')).toBeTrue();
      expect(has('Saldo total $ 11.500,00')).toBeTrue();
      expect(has('Pago mínimo $ 2.300,00')).toBeTrue();
      expect(has('Pagado desde el cierre $ 1.000,00')).toBeTrue();
      expect(has('Saldo a pagar $ 10.500,00')).toBeTrue();
      expect(linkByText('Ver resumen')!.getAttribute('href')).toBe('/cards/statements/2');
    });

    // AC-017-03
    const chipCases: [Partial<ReturnType<typeof lastStatement>>, string][] = [
      [{ outstanding: '0.00', minimumCovered: true }, 'Pagado'],
      [{ outstanding: '9000.00', minimumCovered: true }, 'Mínimo cubierto'],
      [{ dueAt: '2020-01-01T00:00:00Z' }, 'Vencido'],
      [{ dueAt: '2099-01-01T00:00:00Z' }, 'Pendiente']
    ];
    for (const [overrides, label] of chipCases) {
      it('shows the chip "' + label + '"', async () => {
        service.loadCard.and.returnValue(of(card({ lastStatement: lastStatement(overrides) })));
        await open();
        expect(root().querySelector('app-statement-state-chip')!.textContent).toContain(label);
      });
    }

    // AC-017-03
    it('shows "Pagar" when there is something to pay', async () => {
      service.loadCard.and.returnValue(of(card({ lastStatement: lastStatement() })));
      await open();
      expect(linkByText('Pagar')!.getAttribute('href')).toBe('/cards/pay');
    });

    // AC-017-03
    it('does not show "Pagar" when the outstanding is 0.00', async () => {
      service.loadCard.and.returnValue(of(card({ lastStatement: lastStatement({ outstanding: '0.00' }) })));
      await open();
      expect(linkByText('Pagar')).toBeUndefined();
    });

    it('"Nueva compra" links to the purchase form', async () => {
      await open();
      expect(linkByText('Nueva compra')!.getAttribute('href')).toBe('/cards/purchases/new');
      expect(root().querySelector('app-card-blocked-banner')).toBeNull();
    });

    // AC-017-06
    it('BLOCKED: banner with "Pagar ahora", "Nueva compra" disabled with a visible reason', async () => {
      service.loadCard.and.returnValue(of(card({ status: 'BLOCKED', lastStatement: lastStatement() })));
      await open();

      const banner = root().querySelector('app-card-blocked-banner .hb-blocked-banner')!;
      expect(banner.textContent).toContain('Tu tarjeta está bloqueada para compras porque no pagaste el mínimo');
      expect(banner.getAttribute('role')).toBe('region');
      expect(banner.querySelector('a')!.getAttribute('href')).toBe('/cards/pay');
      expect(banner.textContent).toContain('Pagar ahora');

      const newPurchase = buttonByText('Nueva compra')!;
      expect(newPurchase.disabled).toBeTrue();
      const reasonId = newPurchase.getAttribute('aria-describedby')!;
      expect(root().querySelector(`#${reasonId}`)!.textContent).toContain('Bloqueada hasta que pagues el mínimo');
      expect(linkByText('Nueva compra')).toBeUndefined();
      expect(root().querySelector('app-card-visual')!.textContent).toContain('Bloqueada');
    });

    // AC-017-06
    it('announces the banner with role="alert" only when the status changes while on the page', async () => {
      await open();
      service.loadCard.and.returnValue(of(card({ status: 'BLOCKED' })));
      harness.routeDebugElement!.componentInstance.load();
      await settle();

      expect(root().querySelector('app-card-blocked-banner .hb-blocked-banner')!.getAttribute('role')).toBe('alert');
    });

    // AC-017-11
    it('shows a skeleton while loading and an error state with "Reintentar"', async () => {
      const pending = new Subject<CardResponse | null>();
      service.loadCard.and.returnValue(pending);
      await open();
      expect(root().querySelector('.hb-skeleton')).not.toBeNull();

      pending.error(problem(500, 'INTERNAL_ERROR'));
      await settle();
      expect(root().querySelector('app-error-state')).not.toBeNull();

      service.loadCard.and.returnValue(of(card()));
      buttonByText('Reintentar')!.click();
      await settle();
      expect(root().querySelector('app-card-visual')).not.toBeNull();
    });
  });

  describe('tabs', () => {
    // AC-017-07
    it('shows the purchases tab by default and loads only it', async () => {
      await open();
      expect(root().querySelectorAll('[role="tab"]').length).toBe(2);
      expect(root().querySelector('[role="tab"][aria-selected="true"]')!.textContent).toContain('Compras');
      expect(service.purchases).toHaveBeenCalledTimes(1);
      expect(service.statements).not.toHaveBeenCalled();
    });

    // AC-017-07
    it('opens the statements tab from ?tab=statements', async () => {
      await open('/cards?tab=statements');
      expect(root().querySelector('[role="tab"][aria-selected="true"]')!.textContent).toContain('Resúmenes');
      expect(service.statements).toHaveBeenCalledTimes(1);
      expect(root().querySelector('app-card-statements-tab')).not.toBeNull();
    });

    // AC-017-07
    it('keeps the selected tab in the query param', async () => {
      await open();
      (root().querySelectorAll('[role="tab"]')[1] as HTMLElement).click();
      // The tab group emits the change in a microtask after the next change detection.
      await settle();
      await settle();
      await settle();

      expect(TestBed.inject(Router).url).toBe('/cards?tab=statements');
      expect(service.statements).toHaveBeenCalled();
    });

    it('statements empty state says when the next closing is', async () => {
      await open('/cards?tab=statements');
      expect(has('Todavía no cerró ningún resumen')).toBeTrue();
      expect(text()).toMatch(/Próximocierre:\d{2}\/\d{2}\/\d{4}/);
    });
  });
});
