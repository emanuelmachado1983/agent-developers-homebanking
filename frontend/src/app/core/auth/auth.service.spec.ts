import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { LoginResponse, RegisterResponse, UserMeResponse } from '../api/models';
import { AuthService } from './auth.service';
import { SessionService } from './session.service';

describe('AuthService', () => {
  let service: AuthService;
  let httpMock: HttpTestingController;
  let session: SessionService;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      imports: [HttpClientTestingModule]
    });
    service = TestBed.inject(AuthService);
    httpMock = TestBed.inject(HttpTestingController);
    session = TestBed.inject(SessionService);
  });

  afterEach(() => {
    httpMock.verify();
    sessionStorage.clear();
  });

  // AC-005-01
  it('register posts to /auth/register with the request body', () => {
    const response: RegisterResponse = {
      id: '1',
      email: 'new@example.com',
      fullName: 'New User',
      registeredAt: '2026-01-01T00:00:00Z'
    };

    service.register({ email: 'new@example.com', fullName: 'New User', dni: '12345678', password: 'secret1' }).subscribe((body) => {
      expect(body).toEqual(response);
    });

    const req = httpMock.expectOne(`${environment.apiUrl}/auth/register`);
    expect(req.request.method).toBe('POST');
    req.flush(response, { status: 201, statusText: 'Created' });
  });

  // AC-005-01
  it('login stores the access token in the session on success', () => {
    const response: LoginResponse = { accessToken: 'jwt-token', tokenType: 'Bearer', expiresIn: 900 };

    service.login({ email: 'a@a.com', password: 'secret1' }).subscribe();

    const req = httpMock.expectOne(`${environment.apiUrl}/auth/login`);
    expect(req.request.method).toBe('POST');
    req.flush(response);

    expect(session.token()).toBe('jwt-token');
    expect(session.isAuthenticated()).toBe(true);
  });

  it('fetchCurrentUser stores the user in the session', () => {
    const user: UserMeResponse = {
      id: '1',
      email: 'a@a.com',
      fullName: 'A A',
      registeredAt: '2026-01-01T00:00:00Z'
    };

    service.fetchCurrentUser().subscribe();

    const req = httpMock.expectOne(`${environment.apiUrl}/users/me`);
    expect(req.request.method).toBe('GET');
    req.flush(user);

    expect(session.currentUser()).toEqual(user);
  });

  // AC-005-02
  it('logout clears the session', () => {
    session.setSession('token');

    service.logout();

    expect(session.isAuthenticated()).toBe(false);
  });
});
