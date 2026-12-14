import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { Subject, finalize, of } from 'rxjs';
import { PaymentResponse, PaymentStatus } from '../../../../core/api/models';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { PaymentsService } from '../../services/payments.service';
import { PaymentDetailComponent } from './payment-detail.component';

function payment(status: PaymentStatus, overrides: Partial<PaymentResponse> = {}): PaymentResponse {
  return {
    id: 'p-1',
    accountNumber: '0000000001',
    currency: 'ARS',
    billerId: 'northern-electric',
    billerName: 'Northern Electric',
    customerReference: '00123456',
    amount: '15000.00',
    status,
    failureReason: null,
    createdAt: '2026-12-14T10:00:00Z',
    completedAt: null,
    updatedAt: '2026-12-14T10:00:00Z',
    ...overrides
  };
}

describe('PaymentDetailComponent', () => {
  let fixture: ComponentFixture<PaymentDetailComponent>;
  let component: PaymentDetailComponent;
  let polls: Subject<PaymentResponse>[];
  let unsubscribed: number;
  let pollSpy: jasmine.Spy;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return (root().textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' ');
  }

  function chip(): string {
    return (root().querySelector('app-payment-status-chip')?.textContent ?? '').trim();
  }

  function emit(value: PaymentResponse, complete = false): void {
    polls[polls.length - 1].next(value);
    if (complete) {
      polls[polls.length - 1].complete();
    }
    fixture.detectChanges();
  }

  function fail(error: HttpErrorResponse): void {
    polls[polls.length - 1].error(error);
    fixture.detectChanges();
  }

  beforeEach(() => {
    polls = [];
    unsubscribed = 0;
    pollSpy = jasmine.createSpy('pollWhileInProgress').and.callFake(() => {
      const subject = new Subject<PaymentResponse>();
      polls.push(subject);
      return subject.pipe(finalize(() => unsubscribed++));
    });

    TestBed.configureTestingModule({
      imports: [PaymentDetailComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: 'p-1' }) } } },
        {
          provide: PaymentsService,
          useValue: {
            pollWhileInProgress: pollSpy,
            billers: () => of([{ id: 'northern-electric', name: 'Northern Electric', category: 'ELECTRICITY', currency: 'ARS', referencePattern: '\\d+' }])
          }
        },
        {
          provide: AccountsService,
          useValue: { list: () => of([{ accountNumber: '0000000001', type: 'CAJA_AHORRO', currency: 'ARS', balance: '1.00', status: 'ACTIVE', openedAt: '' }]) }
        }
      ]
    });
    fixture = TestBed.createComponent(PaymentDetailComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  // AC-013-07
  it('shows a loading state until the first answer and starts polling the payment of the URL', () => {
    expect(text()).toContain('Buscando tu pago');
    expect(root().querySelector('.hb-skeleton')).not.toBeNull();
    expect(pollSpy).toHaveBeenCalledOnceWith('p-1');
  });

  // AC-013-05
  it('shows the status chip of every status with its label', () => {
    const labels: Record<PaymentStatus, string> = {
      PENDING: 'Procesando…',
      COMPLETED: 'Pagado',
      FAILED: 'Rechazado',
      REQUIRES_ATTENTION: 'En revisión'
    };
    for (const [status, label] of Object.entries(labels)) {
      emit(payment(status as PaymentStatus));
      expect(chip()).withContext(status).toContain(label);
    }
  });

  it('after a polling error with a loaded PENDING payment, shows "Reintentar" and not "Actualizar"', () => {
    emit(payment('PENDING'));
    fail(new HttpErrorResponse({ status: 500, error: { errorCode: 'INTERNAL_ERROR' } }));

    const labels = Array.from(root().querySelectorAll('button')).map((b) => b.textContent ?? '');
    expect(labels.some((l) => l.includes('Reintentar'))).toBeTrue();
    expect(labels.some((l) => l.includes('Actualizar'))).toBeFalse();
  });

  // AC-013-05
  it('goes from "Procesando…" with a spinner to "Pagado" and stops polling', () => {
    emit(payment('PENDING'));
    expect(chip()).toContain('Procesando…');
    expect(root().querySelector('.hb-status-header mat-spinner')).not.toBeNull();
    expect(component.polling()).toBeTrue();
    expect(root().querySelector('mat-card')?.getAttribute('aria-live')).toBe('polite');

    emit(payment('COMPLETED', { completedAt: '2026-12-14T10:00:04Z' }), true);

    expect(chip()).toContain('Pagado');
    expect(root().querySelector('.hb-status-header mat-spinner')).toBeNull();
    expect(component.polling()).toBeFalse();
  });

  it('shows biller, category, reference, account, amount and dates in the language formats', () => {
    emit(payment('COMPLETED', { completedAt: '2026-12-14T10:00:04Z' }), true);

    const content = text();
    expect(content).toContain('Northern Electric');
    expect(content).toContain('Electricidad');
    expect(content).toContain('00123456');
    expect(content).toContain('Caja de ahorro · ARS · 0000 000 001');
    expect(content).toContain('$ 15.000,00');
    expect(content).toContain('Pagado el');
  });

  it('stops polling when the component is destroyed', () => {
    emit(payment('PENDING'));
    fixture.destroy();
    expect(unsubscribed).toBe(1);
  });

  // AC-013-05
  it('after the polling window ends while PENDING, shows a notice and "Actualizar", which polls again', () => {
    emit(payment('PENDING'), true);

    expect(text()).toContain('Esto está tardando más de lo normal');
    const refresh = Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes('Actualizar'));
    expect(refresh).toBeDefined();

    refresh?.click();
    fixture.detectChanges();
    expect(pollSpy).toHaveBeenCalledTimes(2);
  });

  // AC-013-05
  it('FAILED shows the readable reason and a "Intentar de nuevo" link with biller and account', () => {
    emit(payment('FAILED', { failureReason: 'INSUFFICIENT_FUNDS' }), true);

    expect(text()).toContain('Saldo insuficiente');
    const link = Array.from(root().querySelectorAll('a')).find((a) => (a.textContent ?? '').includes('Intentar de nuevo'));
    expect(link?.getAttribute('href')).toBe('/payments/new?biller=northern-electric&account=0000000001');
  });

  it('FAILED with an unknown reason shows a generic message, not the raw code only', () => {
    emit(payment('FAILED', { failureReason: 'SOMETHING' }), true);
    expect(text()).toContain('No se pudo completar el pago');
  });

  // AC-013-05
  it('REQUIRES_ATTENTION shows a neutral message and no technical reason', () => {
    emit(payment('REQUIRES_ATTENTION', { failureReason: null }), true);

    expect(text()).toContain('Estamos revisando este pago; tu dinero está seguro');
    expect(text()).not.toContain('DEBIT_TIMEOUT');
  });

  it('COMPLETED offers "Pagar otro servicio" to /payments/new', () => {
    emit(payment('COMPLETED'), true);

    const link = Array.from(root().querySelectorAll('a')).find((a) => (a.textContent ?? '').includes('Pagar otro servicio'));
    expect(link?.getAttribute('href')).toBe('/payments/new');
  });

  // AC-013-07
  it('404 PAYMENT_NOT_FOUND shows "No encontramos ese pago" with a link to the list', () => {
    fail(new HttpErrorResponse({ status: 404, error: { errorCode: 'PAYMENT_NOT_FOUND' } }));

    expect(text()).toContain('No encontramos ese pago');
    const link = Array.from(root().querySelectorAll('a')).find((a) => a.getAttribute('href') === '/payments' && !a.classList.contains('hb-back-link'));
    expect(link).toBeDefined();
  });

  // AC-013-07
  it('another error shows the message with "Reintentar", which polls again', () => {
    fail(new HttpErrorResponse({ status: 500, error: { errorCode: 'INTERNAL_ERROR' } }));

    expect(root().querySelector('[role="alert"]')).not.toBeNull();
    const retry = Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes('Intentar de nuevo') || (b.textContent ?? '').includes('Reintentar'));
    expect(retry).toBeDefined();
    retry?.click();
    expect(pollSpy).toHaveBeenCalledTimes(2);
  });
});
