import { BreakpointObserver, BreakpointState } from '@angular/cdk/layout';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { TranslocoService } from '@jsverse/transloco';
import { AuthService } from '../auth/auth.service';
import { BOTTOM_NAV_ITEMS, MOBILE_NAV_QUERY, MORE_NAV_ITEMS, NAV_ITEMS, ShellComponent, activeNavPath } from './shell.component';
import { provideI18nTesting } from '../../../testing/i18n-testing';

@Component({ standalone: true, template: '' })
class BlankComponent {}

describe('activeNavPath', () => {
  it('marks each section, including detail and status screens', () => {
    expect(activeNavPath('/accounts')).toBe('/accounts');
    expect(activeNavPath('/accounts/0000001234')).toBe('/accounts');
    expect(activeNavPath('/movements')).toBe('/movements');
    expect(activeNavPath('/movements?account=0000000001')).toBe('/movements');
    expect(activeNavPath('/transfers')).toBe('/transfers');
    expect(activeNavPath('/transfers?page=2')).toBe('/transfers');
    expect(activeNavPath('/transfers/1e9668d7-379d-46e5-89f9-fc09121e918b')).toBe('/transfers');
    expect(activeNavPath('/transfers/new')).toBe('/transfers/new');
    expect(activeNavPath('/fixed-deposits')).toBe('/fixed-deposits');
    expect(activeNavPath('/fixed-deposits/new?account=0000000001')).toBe('/fixed-deposits');
    expect(activeNavPath('/fixed-deposits/1e9668d7-379d-46e5-89f9-fc09121e918b')).toBe('/fixed-deposits');
    expect(activeNavPath('/payments')).toBe('/payments');
    expect(activeNavPath('/payments/new?account=0000000001')).toBe('/payments');
    expect(activeNavPath('/payments/1e9668d7-379d-46e5-89f9-fc09121e918b')).toBe('/payments');
    expect(activeNavPath('/loans')).toBe('/loans');
    expect(activeNavPath('/loans/new?account=0000000001')).toBe('/loans');
    expect(activeNavPath('/loans/1e9668d7-379d-46e5-89f9-fc09121e918b')).toBe('/loans');
    expect(activeNavPath('/login')).toBeNull();
  });

  // AC-013-01
  it('on mobile, /transfers/new belongs to Transfers (there is no New transfer item)', () => {
    expect(activeNavPath('/transfers/new', true)).toBe('/transfers');
    expect(activeNavPath('/transfers/new', false)).toBe('/transfers/new');
    expect(activeNavPath('/payments/new', true)).toBe('/payments');
  });

  // AC-015-01
  it('on mobile, /fixed-deposits/** and /loans/** are highlighted as "More"', () => {
    expect(activeNavPath('/fixed-deposits', true)).toBe('/more');
    expect(activeNavPath('/fixed-deposits/new', true)).toBe('/more');
    expect(activeNavPath('/loans', true)).toBe('/more');
    expect(activeNavPath('/cards')).toBe('/cards');
    expect(activeNavPath('/cards/pay?account=1')).toBe('/cards');
    expect(activeNavPath('/cards/payments/abc', true)).toBe('/more');
    expect(activeNavPath('/loans/abc', true)).toBe('/more');
    expect(activeNavPath('/accounts', true)).toBe('/accounts');
  });
});

describe('ShellComponent navigation', () => {
  let breakpoint: BehaviorSubject<BreakpointState>;
  let fixture: ComponentFixture<ShellComponent>;
  let logout: jasmine.Spy;

  function setMobile(matches: boolean): void {
    breakpoint.next({ matches, breakpoints: { [MOBILE_NAV_QUERY]: matches } });
    fixture.detectChanges();
  }

  function el(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(async () => {
    breakpoint = new BehaviorSubject<BreakpointState>({ matches: false, breakpoints: {} });
    logout = jasmine.createSpy('logout');
    TestBed.configureTestingModule({
      imports: [ShellComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([
          { path: 'accounts', component: BlankComponent },
          { path: 'transfers', component: BlankComponent },
          { path: 'transfers/new', component: BlankComponent },
          { path: 'transfers/:id', component: BlankComponent },
          { path: 'payments', component: BlankComponent },
          { path: 'fixed-deposits', component: BlankComponent },
          { path: 'loans', component: BlankComponent },
          { path: 'loans/:id', component: BlankComponent },
          { path: 'cards', component: BlankComponent },
          { path: 'cards/purchases/new', component: BlankComponent },
          { path: 'cards/statements/:number', component: BlankComponent }
        ]),
        { provide: BreakpointObserver, useValue: { observe: () => breakpoint.asObservable() } },
        { provide: AuthService, useValue: { logout } }
      ]
    });
    fixture = TestBed.createComponent(ShellComponent);
    fixture.detectChanges();
    await fixture.whenStable();
  });

  it('desktop: shows the side navigation and no bottom bar', () => {
    setMobile(false);

    expect(el().querySelector('mat-sidenav nav[aria-label="Navegación principal"]')).not.toBeNull();
    expect(el().querySelector('.hb-bottom-nav')).toBeNull();
  });

  // AC-015-01
  it('has the loans item before the cards item in the side navigation, with its label and icon', () => {
    expect(NAV_ITEMS.length).toBe(8);
    expect(NAV_ITEMS[NAV_ITEMS.length - 2]).toEqual({ path: '/loans', labelKey: 'layout.nav.loans', icon: 'request_quote' });

    setMobile(false);
    const side = Array.from(el().querySelectorAll<HTMLAnchorElement>('mat-sidenav a'));
    expect(side[side.length - 2].getAttribute('href')).toBe('/loans');
    expect(side[side.length - 2].textContent).toContain('Préstamos');
    expect(side[side.length - 2].textContent).toContain('request_quote');
  });

  // AC-017-01
  it('has the cards item last in the side navigation, with its label and icon', () => {
    expect(NAV_ITEMS[NAV_ITEMS.length - 1]).toEqual({ path: '/cards', labelKey: 'layout.nav.cards', icon: 'credit_card' });

    setMobile(false);
    const side = Array.from(el().querySelectorAll<HTMLAnchorElement>('mat-sidenav a'));
    expect(side[side.length - 1].getAttribute('href')).toBe('/cards');
    expect(side[side.length - 1].textContent).toContain('Tarjetas');
    expect(side[side.length - 1].textContent).toContain('credit_card');
  });

  // AC-017-01
  it('desktop: Tarjetas is highlighted on /cards/... and "Más" on mobile; the menu marks it', async () => {
    const router = TestBed.inject(Router);
    setMobile(false);
    await router.navigateByUrl('/cards/purchases/new');
    fixture.detectChanges();
    const current = el().querySelectorAll('mat-sidenav a[aria-current="page"]');
    expect(current.length).toBe(1);
    expect(current[0].textContent).toContain('Tarjetas');

    setMobile(true);
    await router.navigateByUrl('/cards/statements/2');
    fixture.detectChanges();
    expect(moreButton().classList).toContain('hb-bottom-nav__item--active');
    moreButton().click();
    fixture.detectChanges();
    const marked = el().querySelectorAll('[role="menu"] [aria-current="page"]');
    expect(marked.length).toBe(1);
    expect(marked[0].getAttribute('href')).toBe('/cards');
  });

  it('mobile: replaces the side navigation with a bottom bar with visible labels', () => {
    setMobile(true);

    expect(el().querySelector('mat-sidenav')).toBeNull();
    const links = Array.from(el().querySelectorAll<HTMLAnchorElement>('nav.hb-bottom-nav[aria-label="Navegación principal"] a, nav.hb-bottom-nav[aria-label="Navegación principal"] button'));
    expect(links.map((a) => a.querySelector('.hb-bottom-nav__label')?.textContent?.trim())).toEqual(BOTTOM_NAV_ITEMS.map((i) => TestBed.inject(TranslocoService).translate(i.labelKey)));
    expect(links.map((a) => a.getAttribute('href'))).toEqual([...BOTTOM_NAV_ITEMS.slice(0, 4).map((i) => i.path), null]);
  });

  it('mobile: marks the current section with aria-current, also on the transfer status screen', async () => {
    setMobile(true);
    const router = TestBed.inject(Router);

    await router.navigateByUrl('/transfers/abc');
    fixture.detectChanges();
    let current = el().querySelectorAll('.hb-bottom-nav a[aria-current="page"]');
    expect(current.length).toBe(1);
    expect(current[0].textContent).toContain('Transferencias');
    expect(current[0].classList).toContain('hb-bottom-nav__item--active');

    await router.navigateByUrl('/transfers/new');
    fixture.detectChanges();
    current = el().querySelectorAll('.hb-bottom-nav a[aria-current="page"]');
    expect(current.length).toBe(1);
    expect(current[0].textContent).toContain('Transferencias');
  });

  // AC-015-01
  it('side navigation has eight items: Pagos before Plazos fijos, Préstamos, Tarjetas last', () => {
    setMobile(false);

    const side = Array.from(el().querySelectorAll<HTMLAnchorElement>('mat-sidenav a'));
    expect(side.map((a) => a.getAttribute('href'))).toEqual([
      '/accounts',
      '/movements',
      '/transfers',
      '/transfers/new',
      '/payments',
      '/fixed-deposits',
      '/loans',
      '/cards'
    ]);
    expect(side[4].textContent).toContain('Pagos');
  });

  // AC-015-01
  it('bottom bar has five items (Cuentas, Movimientos, Transferencias, Pagos, Más) without Nueva transferencia', () => {
    setMobile(true);

    const labels = Array.from(el().querySelectorAll('nav.hb-bottom-nav .hb-bottom-nav__label')).map((e) => e.textContent?.trim());
    expect(labels).toEqual(['Cuentas', 'Movimientos', 'Transferencias', 'Pagos', 'Más']);
    expect(el().querySelector('nav.hb-bottom-nav a[href="/transfers/new"]')).toBeNull();
    expect(el().querySelector('nav.hb-bottom-nav a[href="/fixed-deposits"]')).toBeNull();
    expect(BOTTOM_NAV_ITEMS.length).toBe(5);
    expect(MORE_NAV_ITEMS.map((i) => i.path)).toEqual(['/fixed-deposits', '/loans', '/cards']);
  });

  function moreButton(): HTMLButtonElement {
    return el().querySelector<HTMLButtonElement>('nav.hb-bottom-nav button.hb-bottom-nav__more')!;
  }

  // AC-015-01
  it('mobile: "Más" opens a menu with Plazos fijos and Préstamos, with icons', () => {
    setMobile(true);
    expect(el().querySelector('[role="menu"]')).toBeNull();
    expect(moreButton().getAttribute('aria-expanded')).toBe('false');
    expect(moreButton().textContent).toContain('more_horiz');

    moreButton().click();
    fixture.detectChanges();

    expect(moreButton().getAttribute('aria-expanded')).toBe('true');
    const items = Array.from(el().querySelectorAll<HTMLAnchorElement>('[role="menu"] [role="menuitem"]'));
    expect(items.map((a) => a.getAttribute('href'))).toEqual(['/fixed-deposits', '/loans', '/cards']);
    expect(items.map((a) => a.textContent)).toEqual([
      jasmine.stringContaining('Plazos fijos'),
      jasmine.stringContaining('Préstamos'),
      jasmine.stringContaining('Tarjetas')
    ]);
    expect(items[1].textContent).toContain('request_quote');
  });

  // AC-015-01, AC-015-11
  it('the menu moves the focus to its first item, closes on Escape and returns the focus to "Más"', async () => {
    setMobile(true);
    moreButton().click();
    fixture.detectChanges();
    await fixture.whenStable();

    const items = Array.from(el().querySelectorAll<HTMLAnchorElement>('[role="menuitem"]'));
    expect(document.activeElement).toBe(items[0]);

    items[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    expect(document.activeElement).toBe(items[1]);
    items[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    expect(document.activeElement).toBe(items[2]);
    items[2].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    expect(document.activeElement).toBe(items[0]);

    items[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(el().querySelector('[role="menu"]')).toBeNull();
    expect(document.activeElement).toBe(moreButton());
  });

  // AC-015-01
  it('the menu closes when an item is chosen and when the backdrop is clicked', async () => {
    setMobile(true);
    moreButton().click();
    fixture.detectChanges();
    el().querySelector<HTMLAnchorElement>('[role="menuitem"][href="/loans"]')!.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(el().querySelector('[role="menu"]')).toBeNull();

    moreButton().click();
    fixture.detectChanges();
    el().querySelector<HTMLElement>('.hb-more-backdrop')!.click();
    fixture.detectChanges();
    expect(el().querySelector('[role="menu"]')).toBeNull();
  });

  it('the menu is inside the bottom bar, aria-controls exists only while open, Home/End move the focus', async () => {
    setMobile(true);
    expect(moreButton().hasAttribute('aria-controls')).toBeFalse();
    moreButton().click();
    fixture.detectChanges();
    await fixture.whenStable();

    const menu = el().querySelector('nav.hb-bottom-nav #hb-more-menu');
    expect(menu).not.toBeNull();
    expect(moreButton().getAttribute('aria-controls')).toBe('hb-more-menu');
    const items = Array.from(el().querySelectorAll<HTMLAnchorElement>('[role="menuitem"]'));
    items[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'End', bubbles: true }));
    expect(document.activeElement).toBe(items[items.length - 1]);
    items[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'Home', bubbles: true }));
    expect(document.activeElement).toBe(items[0]);
  });

  it('the menu closes on any navigation, for example browser Back', async () => {
    setMobile(true);
    const router = TestBed.inject(Router);
    moreButton().click();
    fixture.detectChanges();
    expect(el().querySelector('[role="menu"]')).not.toBeNull();

    await router.navigateByUrl('/accounts');
    fixture.detectChanges();
    expect(el().querySelector('[role="menu"]')).toBeNull();
  });

  it('"Más" carries aria-current while a section of its menu is open', async () => {
    setMobile(true);
    await TestBed.inject(Router).navigateByUrl('/loans');
    fixture.detectChanges();
    expect(moreButton().getAttribute('aria-current')).toBe('page');
  });

  // AC-015-01
  it('mobile: "Más" is highlighted on /fixed-deposits and /loans/..., and the menu marks the current item', async () => {
    setMobile(true);
    const router = TestBed.inject(Router);

    await router.navigateByUrl('/loans/abc');
    fixture.detectChanges();
    expect(moreButton().classList).toContain('hb-bottom-nav__item--active');
    expect(el().querySelectorAll('.hb-bottom-nav a[aria-current="page"]').length).toBe(0);
    moreButton().click();
    fixture.detectChanges();
    const current = el().querySelectorAll('[role="menu"] [aria-current="page"]');
    expect(current.length).toBe(1);
    expect(current[0].getAttribute('href')).toBe('/loans');

    await router.navigateByUrl('/fixed-deposits');
    fixture.detectChanges();
    expect(moreButton().classList).toContain('hb-bottom-nav__item--active');

    await router.navigateByUrl('/accounts');
    fixture.detectChanges();
    expect(moreButton().classList).not.toContain('hb-bottom-nav__item--active');
  });

  // AC-015-01
  it('desktop: Préstamos is highlighted in the side navigation on /loans/...', async () => {
    setMobile(false);
    await TestBed.inject(Router).navigateByUrl('/loans/abc');
    fixture.detectChanges();

    const current = el().querySelectorAll('mat-sidenav a[aria-current="page"]');
    expect(current.length).toBe(1);
    expect(current[0].textContent).toContain('Préstamos');
  });

  it('desktop: marks the current section in the side navigation with aria-current', async () => {
    setMobile(false);
    await TestBed.inject(Router).navigateByUrl('/accounts');
    fixture.detectChanges();

    const current = el().querySelectorAll('mat-sidenav a[aria-current="page"]');
    expect(current.length).toBe(1);
    expect(current[0].textContent).toContain('Cuentas');
  });

  // AC-009-02, AC-009-03
  it('has the ES/EN selector in the app bar and switching changes the navigation texts without reloading', async () => {
    const toolbar = el().querySelector('mat-toolbar') as HTMLElement;
    const buttons = Array.from(toolbar.querySelectorAll<HTMLButtonElement>('app-language-switcher button'));
    expect(buttons.map((b) => b.textContent?.trim())).toEqual(['ES', 'EN']);
    expect(el().querySelector('nav')?.getAttribute('aria-label')).toBe('Navegación principal');

    buttons[1].click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(document.documentElement.lang).toBe('en');
    expect(el().querySelector('nav')?.getAttribute('aria-label')).toBe('Main navigation');
    expect(toolbar.querySelector('button[aria-label="Log out"]')).not.toBeNull();
  });

  // AC-005-02
  it('logout clears the session and goes to /login', () => {
    const navigate = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
    (el().querySelector('button[aria-label="Cerrar sesión"]') as HTMLButtonElement).click();

    expect(logout).toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith(['/login']);
  });
});
