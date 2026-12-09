import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, provideRouter, Router, RouterStateSnapshot, UrlTree } from '@angular/router';
import { authGuard } from './auth.guard';
import { SessionService } from './session.service';

describe('authGuard', () => {
  let session: SessionService;
  let router: Router;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([])]
    });
    session = TestBed.inject(SessionService);
    router = TestBed.inject(Router);
  });

  afterEach(() => {
    sessionStorage.clear();
  });

  function runGuard() {
    return TestBed.runInInjectionContext(() =>
      authGuard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot)
    );
  }

  // AC-005-02
  it('allows navigation when the user is authenticated', () => {
    session.setSession('token');

    expect(runGuard()).toBe(true);
  });

  // AC-005-02
  it('redirects to /login when there is no session', () => {
    const result = runGuard();

    expect(result).not.toBe(true);
    const urlTree = result as UrlTree;
    expect(router.serializeUrl(urlTree)).toBe('/login');
  });
});
