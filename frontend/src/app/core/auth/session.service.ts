import { Injectable, signal } from '@angular/core';
import { UserMeResponse } from '../api/models';

const TOKEN_KEY = 'hb_access_token';
const USER_KEY = 'hb_current_user';

/**
 * Holds the session token in memory (signal) and mirrors it to sessionStorage so a page
 * reload keeps the session, while closing the tab clears it (sessionStorage semantics).
 * The token is never logged.
 */
@Injectable({ providedIn: 'root' })
export class SessionService {
  private readonly tokenSignal = signal<string | null>(this.readToken());
  private readonly userSignal = signal<UserMeResponse | null>(this.readUser());

  readonly token = this.tokenSignal.asReadonly();
  readonly currentUser = this.userSignal.asReadonly();

  isAuthenticated(): boolean {
    return this.tokenSignal() !== null;
  }

  setSession(token: string, user: UserMeResponse | null = null): void {
    this.tokenSignal.set(token);
    sessionStorage.setItem(TOKEN_KEY, token);
    if (user) {
      this.setUser(user);
    }
  }

  setUser(user: UserMeResponse): void {
    this.userSignal.set(user);
    sessionStorage.setItem(USER_KEY, JSON.stringify(user));
  }

  clear(): void {
    this.tokenSignal.set(null);
    this.userSignal.set(null);
    sessionStorage.removeItem(TOKEN_KEY);
    sessionStorage.removeItem(USER_KEY);
  }

  private readToken(): string | null {
    return sessionStorage.getItem(TOKEN_KEY);
  }

  private readUser(): UserMeResponse | null {
    const raw = sessionStorage.getItem(USER_KEY);
    if (!raw) {
      return null;
    }
    try {
      return JSON.parse(raw) as UserMeResponse;
    } catch {
      return null;
    }
  }
}
