import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { environment } from '../../../environments/environment';
import { LoginRequest, LoginResponse, RegisterRequest, RegisterResponse, UserMeResponse } from '../api/models';
import { SessionService } from './session.service';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly session = inject(SessionService);
  private readonly baseUrl = environment.apiUrl;

  register(request: RegisterRequest): Observable<RegisterResponse> {
    return this.http.post<RegisterResponse>(`${this.baseUrl}/auth/register`, request);
  }

  login(request: LoginRequest): Observable<LoginResponse> {
    return this.http.post<LoginResponse>(`${this.baseUrl}/auth/login`, request).pipe(
      tap((response) => this.session.setSession(response.accessToken))
    );
  }

  fetchCurrentUser(): Observable<UserMeResponse> {
    return this.http.get<UserMeResponse>(`${this.baseUrl}/users/me`).pipe(
      tap((user) => this.session.setUser(user))
    );
  }

  logout(): void {
    this.session.clear();
  }
}
