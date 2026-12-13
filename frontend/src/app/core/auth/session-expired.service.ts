import { Injectable, signal } from '@angular/core';

/**
 * Flag set by the error interceptor when a 401 forces a logout, so the login screen can
 * show the "session expired" message instead of silently redirecting (UI-GUIDELINES: Session expired).
 */
@Injectable({ providedIn: 'root' })
export class SessionExpiredService {
  private readonly expiredSignal = signal(false);
  readonly expired = this.expiredSignal.asReadonly();

  markExpired(): void {
    this.expiredSignal.set(true);
  }

  acknowledge(): void {
    this.expiredSignal.set(false);
  }
}
