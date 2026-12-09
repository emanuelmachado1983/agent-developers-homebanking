import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { environment } from '../../../environments/environment';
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

  // AC-005-02
  it('clears the session, marks it expired and redirects to /login on a 401 from a protected endpoint', () => {
    session.setSession('expired-token');

    httpClient.get(`${environment.apiUrl}/accounts`).subscribe({ error: () => {} });

    const req = httpMock.expectOne(`${environment.apiUrl}/accounts`);
    req.flush({ errorCode: 'UNAUTHORIZED' }, { status: 401, statusText: 'Unauthorized' });

    expect(session.isAuthenticated()).toBe(false);
    expect(sessionExpired.expired()).toBe(true);
    expect(router.navigate).toHaveBeenCalledWith(['/login']);
  });

  // AC-005-06
  it('does not mark the session expired for a 401 on the login endpoint (wrong credentials)', () => {
    httpClient.post(`${environment.apiUrl}/auth/login`, {}).subscribe({ error: () => {} });

    const req = httpMock.expectOne(`${environment.apiUrl}/auth/login`);
    req.flush({ errorCode: 'UNAUTHORIZED' }, { status: 401, statusText: 'Unauthorized' });

    expect(sessionExpired.expired()).toBe(false);
    expect(router.navigate).not.toHaveBeenCalled();
  });

  // AC-005-06
  it('does not log out on a 401 from a foreign origin', () => {
    session.setSession('token');

    httpClient.get('https://other.example.com/data').subscribe({ error: () => {} });

    httpMock.expectOne('https://other.example.com/data')
      .flush({}, { status: 401, statusText: 'Unauthorized' });

    expect(session.isAuthenticated()).toBe(true);
    expect(sessionExpired.expired()).toBe(false);
    expect(router.navigate).not.toHaveBeenCalled();
  });

  // AC-005-06
  it('passes through non-401 errors without touching the session', () => {
    session.setSession('token');

    httpClient.get(`${environment.apiUrl}/accounts`).subscribe({ error: () => {} });

    const req = httpMock.expectOne(`${environment.apiUrl}/accounts`);
    req.flush({ errorCode: 'ACCOUNT_NOT_FOUND' }, { status: 404, statusText: 'Not Found' });

    expect(session.isAuthenticated()).toBe(true);
    expect(router.navigate).not.toHaveBeenCalled();
  });
});
