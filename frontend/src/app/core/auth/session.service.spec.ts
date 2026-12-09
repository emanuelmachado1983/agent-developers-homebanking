import { TestBed } from '@angular/core/testing';
import { SessionService } from './session.service';
import { UserMeResponse } from '../api/models';

describe('SessionService', () => {
  let service: SessionService;

  const user: UserMeResponse = {
    id: '11111111-1111-1111-1111-111111111111',
    email: 'test@example.com',
    fullName: 'Test User',
    registeredAt: '2026-01-01T00:00:00Z'
  };

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({});
    service = TestBed.inject(SessionService);
  });

  afterEach(() => {
    sessionStorage.clear();
  });

  it('starts without a session when sessionStorage is empty', () => {
    expect(service.isAuthenticated()).toBe(false);
    expect(service.token()).toBeNull();
  });

  it('setSession stores the token in memory and in sessionStorage', () => {
    service.setSession('abc.def.ghi');

    expect(service.isAuthenticated()).toBe(true);
    expect(service.token()).toBe('abc.def.ghi');
    expect(sessionStorage.getItem('hb_access_token')).toBe('abc.def.ghi');
  });

  it('setUser stores the current user in memory and in sessionStorage', () => {
    service.setUser(user);

    expect(service.currentUser()).toEqual(user);
    expect(JSON.parse(sessionStorage.getItem('hb_current_user')!)).toEqual(user);
  });

  it('a new instance reads the token back from sessionStorage (survives reload)', () => {
    service.setSession('token-123', user);

    const freshService = new SessionService();

    expect(freshService.isAuthenticated()).toBe(true);
    expect(freshService.token()).toBe('token-123');
    expect(freshService.currentUser()).toEqual(user);
  });

  // AC-005-02
  it('clear removes the token and the user from memory and sessionStorage', () => {
    service.setSession('token-123', user);

    service.clear();

    expect(service.isAuthenticated()).toBe(false);
    expect(service.token()).toBeNull();
    expect(service.currentUser()).toBeNull();
    expect(sessionStorage.getItem('hb_access_token')).toBeNull();
    expect(sessionStorage.getItem('hb_current_user')).toBeNull();
  });
});
