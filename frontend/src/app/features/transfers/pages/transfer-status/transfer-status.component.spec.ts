import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { Subject, finalize } from 'rxjs';
import { TransferResponse, TransferStatus } from '../../../../core/api/models';
import { TransfersService } from '../../services/transfers.service';
import { TransferStatusComponent } from './transfer-status.component';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';

function transfer(status: TransferStatus, failureReason: string | null = null): TransferResponse {
  return {
    id: 'transfer-1',
    sourceAccountNumber: '0000000001',
    destinationAccountNumber: '0000000002',
    amount: '1500.50',
    currency: 'ARS',
    description: null,
    status,
    failureReason,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z'
  };
}

describe('TransferStatusComponent', () => {
  let fixture: ComponentFixture<TransferStatusComponent>;
  let component: TransferStatusComponent;
  let polls: Subject<TransferResponse>[];
  let unsubscribed: number;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return (root().textContent ?? '').replace(/\u00A0/g, ' ');
  }

  function button(label: string): HTMLButtonElement | undefined {
    return Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes(label));
  }

  beforeEach(() => {
    polls = [];
    unsubscribed = 0;
    const pollUntilFinal = jasmine.createSpy('pollUntilFinal').and.callFake(() => {
      const subject = new Subject<TransferResponse>();
      polls.push(subject);
      return subject.pipe(finalize(() => unsubscribed++));
    });

    TestBed.configureTestingModule({
      imports: [TransferStatusComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: 'transfer-1' }) } } },
        { provide: TransfersService, useValue: { pollUntilFinal } }
      ]
    });
    fixture = TestBed.createComponent(TransferStatusComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  // AC-005-04
  it('shows "Procesando" with a spinner and then "Completada"', () => {
    polls[0].next(transfer('PENDING'));
    fixture.detectChanges();
    expect(text()).toContain('Procesando');
    expect(root().querySelector('.hb-status-header mat-spinner')).not.toBeNull();

    polls[0].next(transfer('COMPLETED'));
    polls[0].complete();
    fixture.detectChanges();

    expect(text()).toContain('Completada');
    expect(root().querySelector('.hb-status-header mat-spinner')).toBeNull();
    expect(text()).not.toContain('sigue procesándose');
  });

  // AC-005-04
  it('shows the failure reason "Saldo insuficiente" when the transfer FAILED', () => {
    polls[0].next(transfer('FAILED', 'INSUFFICIENT_FUNDS'));
    polls[0].complete();
    fixture.detectChanges();

    expect(text()).toContain('Saldo insuficiente');
    expect(root().querySelector('[role="alert"]')?.textContent).toContain('Saldo insuficiente');
  });

  // AC-005-04
  it('when polling ends (timeout) without a final state it stops the spinner and offers "Actualizar" and a link', () => {
    polls[0].next(transfer('DEBITED'));
    polls[0].complete();
    fixture.detectChanges();

    expect(text()).toContain('Tu transferencia sigue procesándose');
    expect(root().querySelector('.hb-status-header mat-spinner')).toBeNull();
    expect(root().querySelector('.hb-warning a[href="/transfers"]')).not.toBeNull();

    button('Actualizar')!.click();
    fixture.detectChanges();

    expect(polls.length).toBe(2);
    expect(root().querySelector('.hb-status-header mat-spinner')).not.toBeNull();
    expect(text()).not.toContain('sigue procesándose');
    // The loaded transfer stays visible while polling again.
    expect(text()).toContain('$ 1.500,50');
  });

  // AC-005-04
  it('a transient polling error keeps the loaded transfer visible with a non-blocking error and "Reintentar"', () => {
    polls[0].next(transfer('PENDING'));
    polls[0].error(new HttpErrorResponse({ status: 503 }));
    fixture.detectChanges();

    expect(text()).toContain('$ 1.500,50');
    expect(root().querySelector('[role="alert"]')?.textContent).toContain('Reintentar');

    button('Reintentar')!.click();
    fixture.detectChanges();

    expect(polls.length).toBe(2);
    expect(component.pollError()).toBeNull();
  });

  // AC-005-10
  it('shows the error state with "Reintentar" when the first load fails, and retries', () => {
    polls[0].error(new HttpErrorResponse({
      status: 404,
      error: { type: 'x', title: 'x', status: 404, detail: 'x', errorCode: 'TRANSFER_NOT_FOUND' }
    }));
    fixture.detectChanges();

    expect(text()).toContain('No encontramos esa transferencia.');
    button('Reintentar')!.click();
    fixture.detectChanges();

    expect(polls.length).toBe(2);
    expect(text()).toContain('Buscando tu transferencia');
  });

  // AC-005-10
  it('shows a loading state before the first response', () => {
    expect(text()).toContain('Buscando tu transferencia');
  });

  // AC-005-04
  it('unsubscribes from the polling when destroyed', () => {
    polls[0].next(transfer('PENDING'));
    expect(unsubscribed).toBe(0);

    fixture.destroy();

    expect(unsubscribed).toBe(1);
    expect(polls[0].observed).toBeFalse();
  });
});
