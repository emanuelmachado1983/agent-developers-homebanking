import { BreakpointObserver, BreakpointState } from '@angular/cdk/layout';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { Router, provideRouter } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { TranslocoService } from '@jsverse/transloco';
import { AuthService } from '../auth/auth.service';
import { BOTTOM_NAV_ITEMS, MOBILE_NAV_QUERY, NAV_ITEMS, ShellComponent, activeNavPath } from './shell.component';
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
    expect(activeNavPath('/login')).toBeNull();
  });

  // AC-013-01
  it('on mobile, /transfers/new belongs to Transfers (there is no New transfer item)', () => {
    expect(activeNavPath('/transfers/new', true)).toBe('/transfers');
    expect(activeNavPath('/transfers/new', false)).toBe('/transfers/new');
    expect(activeNavPath('/payments/new', true)).toBe('/payments');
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
          { path: 'payments', component: BlankComponent }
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

  // AC-011-01
  it('has the fixed deposits item last, with its label, in the side navigation and in the bottom bar', () => {
    expect(NAV_ITEMS.length).toBe(6);
    expect(NAV_ITEMS[NAV_ITEMS.length - 1]).toEqual({ path: '/fixed-deposits', labelKey: 'layout.nav.fixedDeposits', icon: 'savings' });

    setMobile(false);
    const side = Array.from(el().querySelectorAll<HTMLAnchorElement>('mat-sidenav a'));
    expect(side[side.length - 1].getAttribute('href')).toBe('/fixed-deposits');
    expect(side[side.length - 1].textContent).toContain('Plazos fijos');

    setMobile(true);
    const bottom = Array.from(el().querySelectorAll<HTMLAnchorElement>('nav.hb-bottom-nav a'));
    expect(bottom[bottom.length - 1].getAttribute('href')).toBe('/fixed-deposits');
    expect(bottom[bottom.length - 1].querySelector('.hb-bottom-nav__label')?.textContent?.trim()).toBe('Plazos fijos');
  });

  it('mobile: replaces the side navigation with a bottom bar with visible labels', () => {
    setMobile(true);

    expect(el().querySelector('mat-sidenav')).toBeNull();
    const links = Array.from(el().querySelectorAll<HTMLAnchorElement>('nav.hb-bottom-nav[aria-label="Navegación principal"] a'));
    expect(links.map((a) => a.querySelector('.hb-bottom-nav__label')?.textContent?.trim())).toEqual(BOTTOM_NAV_ITEMS.map((i) => TestBed.inject(TranslocoService).translate(i.labelKey)));
    expect(links.map((a) => a.getAttribute('href'))).toEqual(BOTTOM_NAV_ITEMS.map((i) => i.path));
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

  // AC-013-01
  it('side navigation has six items with Pagos after Nueva transferencia and before Plazos fijos', () => {
    setMobile(false);

    const side = Array.from(el().querySelectorAll<HTMLAnchorElement>('mat-sidenav a'));
    expect(side.map((a) => a.getAttribute('href'))).toEqual([
      '/accounts',
      '/movements',
      '/transfers',
      '/transfers/new',
      '/payments',
      '/fixed-deposits'
    ]);
    expect(side[4].textContent).toContain('Pagos');
  });

  // AC-013-01
  it('bottom bar has five items (Cuentas, Movimientos, Transferencias, Pagos, Plazos fijos) without Nueva transferencia', () => {
    setMobile(true);

    const labels = Array.from(el().querySelectorAll('nav.hb-bottom-nav .hb-bottom-nav__label')).map((e) => e.textContent?.trim());
    expect(labels).toEqual(['Cuentas', 'Movimientos', 'Transferencias', 'Pagos', 'Plazos fijos']);
    expect(el().querySelector('nav.hb-bottom-nav a[href="/transfers/new"]')).toBeNull();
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
