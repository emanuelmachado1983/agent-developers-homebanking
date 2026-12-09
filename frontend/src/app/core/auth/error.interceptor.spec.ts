import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { errorInterceptor } from './error.interceptor';
import { SessionService } from './session.service';
import { SessionExpiredService } from './session-expired.service';

describe('errorInterceptor', () => {
  let httpClient: HttpClient;
  let httpMock: HttpTestingController;
  let session: SessionService;
  let sessionExpired: SessionExpiredService;
  let router: Router;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([errorInterceptor])),
        provideHttpClientTesting(),
        provideRouter([])
      ]
    });
    httpClient = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
    session = TestBed.inject(SessionService);
    sessionExpired = TestBed.inject(SessionExpiredService);
    router = TestBed.inject(Router);
    spyOn(router, 'navigate').and.resolveTo(true);
  });

  afterEach(() => {
    httpMock.verify();
    sessionStorage.clear();
  });

  it('clears the session, marks it expired and redirects to /login on a 401 from a protected endpoint', () => {
    session.setSession('expired-token');

    httpClient.get('/api/accounts').subscribe({ error: () => {} });

    const req = httpMock.expectOne('/api/accounts');
    req.flush({ errorCode: 'UNAUTHORIZED' }, { status: 401, statusText: 'Unauthorized' });

    expect(session.isAuthenticated()).toBe(false);
    expect(sessionExpired.expired()).toBe(true);
    expect(router.navigate).toHaveBeenCalledWith(['/login']);
  });

  it('does not mark the session expired for a 401 on the login endpoint (wrong credentials)', () => {
    httpClient.post('/api/auth/login', {}).subscribe({ error: () => {} });

    const req = httpMock.expectOne('/api/auth/login');
    req.flush({ errorCode: 'UNAUTHORIZED' }, { status: 401, statusText: 'Unauthorized' });

    expect(sessionExpired.expired()).toBe(false);
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('passes through non-401 errors without touching the session', () => {
    session.setSession('token');

    httpClient.get('/api/accounts').subscribe({ error: () => {} });

    const req = httpMock.expectOne('/api/accounts');
    req.flush({ errorCode: 'ACCOUNT_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });

    expect(session.isAuthenticated()).toBe(true);
    expect(router.navigate).not.toHaveBeenCalled();
  });
});
