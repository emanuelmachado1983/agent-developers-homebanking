import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { authInterceptor } from './auth.interceptor';
import { SessionService } from './session.service';

describe('authInterceptor', () => {
  let httpClient: HttpClient;
  let httpMock: HttpTestingController;
  let session: SessionService;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting()
      ]
    });
    httpClient = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
    session = TestBed.inject(SessionService);
  });

  afterEach(() => {
    httpMock.verify();
    sessionStorage.clear();
  });

  // AC-005-06
  it('adds the Authorization header when a token exists', () => {
    session.setSession('my-token');

    httpClient.get(`${environment.apiUrl}/accounts`).subscribe();

    const req = httpMock.expectOne(`${environment.apiUrl}/accounts`);
    expect(req.request.headers.get('Authorization')).toBe('Bearer my-token');
    req.flush({});
  });

  // AC-005-06
  it('does not add the Authorization header to a foreign origin (no token leak)', () => {
    session.setSession('my-token');

    httpClient.get('https://other.example.com/data').subscribe();

    const req = httpMock.expectOne('https://other.example.com/data');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });

  // AC-005-06
  it('does not add the Authorization header when there is no session', () => {
    httpClient.get(`${environment.apiUrl}/accounts`).subscribe();

    const req = httpMock.expectOne(`${environment.apiUrl}/accounts`);
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });
});
