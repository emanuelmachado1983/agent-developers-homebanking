import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { LedgerEntryType, MovementResponse, MovementSummaryResponse, Page } from '../../../core/api/models';

/** Filters of the statement as the API takes them: `from`/`to` are UTC instants (half-open range). */
export interface MovementQuery {
  accountNumber?: string | null;
  from?: string | null;
  to?: string | null;
  entryTypes?: readonly LedgerEntryType[];
}

@Injectable({ providedIn: 'root' })
export class MovementsService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${environment.apiUrl}/movements`;

  list(query: MovementQuery, page: number, size: number): Observable<Page<MovementResponse>> {
    const params = this.filterParams(query).set('page', String(page)).set('size', String(size));
    return this.http.get<Page<MovementResponse>>(this.baseUrl, { params });
  }

  summary(query: MovementQuery): Observable<MovementSummaryResponse> {
    return this.http.get<MovementSummaryResponse>(`${this.baseUrl}/summary`, { params: this.filterParams(query) });
  }

  /** Optional filters are left out when empty; `entryType` is repeated once per value. */
  private filterParams(query: MovementQuery): HttpParams {
    let params = new HttpParams();
    if (query.accountNumber) {
      params = params.set('accountNumber', query.accountNumber);
    }
    if (query.from) {
      params = params.set('from', query.from);
    }
    if (query.to) {
      params = params.set('to', query.to);
    }
    for (const type of query.entryTypes ?? []) {
      params = params.append('entryType', type);
    }
    return params;
  }
}
