import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { SessionService } from './session.service';
import { SessionExpiredService } from './session-expired.service';

const PUBLIC_AUTH_PATHS = ['/auth/login', '/auth/register'];

/**
 * Any 401 response (except from the login/register endpoints themselves, where a 401 is a
 * normal "wrong credentials" business outcome, not a session expiration) clears the session
 * and redirects to /login, showing "Tu sesión expiró" there.
 */
export const errorInterceptor: HttpInterceptorFn = (req, next) => {
  const session = inject(SessionService);
  const sessionExpired = inject(SessionExpiredService);
  const router = inject(Router);

  return next(req).pipe(
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse && error.status === 401) {
        const isPublicAuthCall = PUBLIC_AUTH_PATHS.some((path) => req.url.includes(path));
        if (!isPublicAuthCall) {
          const hadSession = session.isAuthenticated();
          session.clear();
          if (hadSession) {
            sessionExpired.markExpired();
          }
          router.navigate(['/login']);
        }
      }
      return throwError(() => error);
    })
  );
};
