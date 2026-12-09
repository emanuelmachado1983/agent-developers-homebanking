import { HttpClient, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { EMPTY, Observable, expand, timer, switchMap } from 'rxjs';
import { environment } from '../../../../environments/environment';
import { CreateTransferRequest, CreateTransferResponse, Page, TRANSFER_FINAL_STATES, TransferResponse } from '../../../core/api/models';

export const TRANSFER_POLL_INTERVAL_MS = 1000;
export const TRANSFER_POLL_MAX_MS = 30000;

function isFinalStatus(transfer: TransferResponse): boolean {
  return (TRANSFER_FINAL_STATES as readonly string[]).includes(transfer.status);
}

@Injectable({ providedIn: 'root' })
export class TransfersService {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = `${environment.apiUrl}/transfers`;

  create(request: CreateTransferRequest): Observable<HttpResponse<CreateTransferResponse>> {
    return this.http.post<CreateTransferResponse>(this.baseUrl, request, { observe: 'response' });
  }

  get(id: string): Observable<TransferResponse> {
    return this.http.get<TransferResponse>(`${this.baseUrl}/${encodeURIComponent(id)}`);
  }

  list(page: number, size = 20): Observable<Page<TransferResponse>> {
    return this.http.get<Page<TransferResponse>>(this.baseUrl, { params: { page, size } });
  }

  /**
   * Polls `GET /api/transfers/{id}` every `intervalMs` until a final state (COMPLETED,
   * FAILED, REQUIRES_ATTENTION) or until `maxMs` has elapsed since the first call, whichever
   * comes first. Emits one value per poll, including the first (immediate) one and the final one.
   */
  pollUntilFinal(
    id: string,
    intervalMs: number = TRANSFER_POLL_INTERVAL_MS,
    maxMs: number = TRANSFER_POLL_MAX_MS
  ): Observable<TransferResponse> {
    const deadline = Date.now() + maxMs;

    return this.get(id).pipe(
      expand((transfer) => {
        if (isFinalStatus(transfer) || Date.now() >= deadline) {
          return EMPTY;
        }
        return timer(intervalMs).pipe(switchMap(() => this.get(id)));
      })
    );
  }
}
