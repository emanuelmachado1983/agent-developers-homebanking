import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../../environments/environment';
import {
  AccountResponse,
  LedgerEntryResponse,
  MoneyMovementRequest,
  OpenAccountRequest,
  Page
} from '../../../core/api/models';

@Injectable({ providedIn: 'root' })
export class AccountsService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${environment.apiUrl}/accounts`;

  list(): Observable<AccountResponse[]> {
    return this.http.get<AccountResponse[]>(this.baseUrl);
  }

  get(accountNumber: string): Observable<AccountResponse> {
    return this.http.get<AccountResponse>(`${this.baseUrl}/${encodeURIComponent(accountNumber)}`);
  }

  open(request: OpenAccountRequest): Observable<AccountResponse> {
    return this.http.post<AccountResponse>(this.baseUrl, request);
  }

  entries(accountNumber: string, page: number, size = 20): Observable<Page<LedgerEntryResponse>> {
    return this.http.get<Page<LedgerEntryResponse>>(`${this.baseUrl}/${encodeURIComponent(accountNumber)}/entries`, {
      params: { page, size }
    });
  }

  deposit(accountNumber: string, request: MoneyMovementRequest): Observable<LedgerEntryResponse> {
    return this.http.post<LedgerEntryResponse>(`${this.baseUrl}/${encodeURIComponent(accountNumber)}/deposits`, request);
  }

  withdraw(accountNumber: string, request: MoneyMovementRequest): Observable<LedgerEntryResponse> {
    return this.http.post<LedgerEntryResponse>(`${this.baseUrl}/${encodeURIComponent(accountNumber)}/withdrawals`, request);
  }
}
