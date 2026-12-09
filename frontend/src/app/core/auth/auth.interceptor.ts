import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { environment } from '../../../environments/environment';
import { SessionService } from './session.service';

/**
 * Adds `Authorization: Bearer <token>` to outgoing requests to our API (`environment.apiUrl`) when a session exists.
 * The token never gets logged (we only read it from the signal and set a header).
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  // Never leak the token to a foreign origin: only calls to our own API get the header.
  if (!req.url.startsWith(environment.apiUrl)) {
    return next(req);
  }

  const session = inject(SessionService);
  const token = session.token();

  if (!token) {
    return next(req);
  }

  const authReq = req.clone({
    setHeaders: { Authorization: `Bearer ${token}` }
  });
  return next(authReq);
};
