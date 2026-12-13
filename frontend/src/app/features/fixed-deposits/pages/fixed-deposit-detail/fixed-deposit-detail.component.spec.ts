import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { Subject, finalize, of } from 'rxjs';
import { FixedDepositResponse, FixedDepositStatus } from '../../../../core/api/models';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { FixedDepositsService } from '../../services/fixed-deposits.service';
import { FixedDepositDetailComponent } from './fixed-deposit-detail.component';

function deposit(status: FixedDepositStatus, overrides: Partial<FixedDepositResponse> = {}): FixedDepositResponse {
  return {
    id: 'fd-1',
    accountNumber: '0000000001',
    currency: 'ARS',
    amount: '100000.00',
    termDays: 30,
    annualRate: '29.00',
    interest: '2383.56',
    payoutAmount: '102383.56',
    status,
    failureReason: null,
    createdAt: '2026-12-13T10:00:00Z',
    constitutedAt: null,
    maturesAt: null,
    paidAt: null,
    updatedAt: '2026-12-13T10:00:00Z',
    ...overrides
  };
}

describe('FixedDepositDetailComponent', () => {
  let fixture: ComponentFixture<FixedDepositDetailComponent>;
  let component: FixedDepositDetailComponent;
  let polls: Subject<FixedDepositResponse>[];
  let unsubscribed: number;

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return (root().textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' ');
  }

  function button(label: string): HTMLButtonElement | undefined {
    return Array.from(root().querySelectorAll('button')).find((b) => (b.textContent ?? '').includes(label));
  }

  function chip(): string {
    return (root().querySelector('app-fixed-deposit-status-chip')?.textContent ?? '').trim();
  }

  function emit(value: FixedDepositResponse, complete = false): void {
    polls[polls.length - 1].next(value);
    if (complete) {
      polls[polls.length - 1].complete();
    }
    fixture.detectChanges();
  }

  beforeEach(() => {
    polls = [];
    unsubscribed = 0;
    const pollWhileInProgress = jasmine.createSpy('pollWhileInProgress').and.callFake(() => {
      const subject = new Subject<FixedDepositResponse>();
      polls.push(subject);
      return subject.pipe(finalize(() => unsubscribed++));
    });

    TestBed.configureTestingModule({
      imports: [FixedDepositDetailComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: 'fd-1' }) } } },
        { provide: FixedDepositsService, useValue: { pollWhileInProgress } },
        {
          provide: AccountsService,
          useValue: { list: () => of([{ accountNumber: '0000000001', type: 'CAJA_AHORRO', currency: 'ARS', balance: '1.00', status: 'ACTIVE', openedAt: '' }]) }
        }
      ]
    });
    fixture = TestBed.createComponent(FixedDepositDetailComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  // AC-011-08
  it('shows a loading state until the first answer', () => {
    expect(text()).toContain('Buscando tu plazo fijo');
    expect(root().querySelector('.hb-skeleton')).not.toBeNull();
  });

  // AC-011-05
  it('shows the status chip of every status with its label', () => {
    const labels: Record<FixedDepositStatus, string> = {
      PENDING: 'Procesando…',
      ACTIVE: 'Vigente',
      MATURING: 'Acreditando…',
      PAID: 'Pagado',
      FAILED: 'Rechazado',
      REQUIRES_ATTENTION: 'En revisión'
    };
    for (const [status, label] of Object.entries(labels)) {
      emit(deposit(status as FixedDepositStatus));
      expect(chip()).withContext(status).toContain(label);
    }
  });

  // AC-011-05
  it('goes from "Procesando…" with a spinner to "Vigente" and stops the spinner', () => {
    emit(deposit('PENDING'));
    expect(chip()).toContain('Procesando…');
    expect(root().querySelector('.hb-status-header mat-spinner')).not.toBeNull();
    expect(component.polling()).toBeTrue();

    emit(deposit('ACTIVE', { constitutedAt: '2026-12-13T10:00:05Z', maturesAt: '2027-01-12T10:00:05Z' }), true);

    expect(chip()).toContain('Vigente');
    expect(root().querySelector('.hb-status-header mat-spinner')).toBeNull();
    expect(component.polling()).toBeFalse();
  });

  // AC-011-05
  it('shows all the data of the deposit in the language formats', () => {
    emit(
      deposit('PAID', {
        constitutedAt: '2026-12-13T10:00:05Z',
        maturesAt: '2027-01-12T10:00:05Z',
        paidAt: '2027-01-12T10:00:09Z'
      }),
      true
    );

    const content = text();
    expect(content).toContain('Caja de ahorro · ARS · 0000 000 001');
    expect(content).toContain('$ 100.000,00');
    expect(content).toContain('30 días · TNA 29,00 %');
    expect(content).toContain('$ 2.383,56');
    expect(content).toContain('$ 102.383,56');
    expect(content).toContain('/12/2026');
    expect(content).toContain('/01/2027');
    expect(content).toContain('Tu plazo fijo se pagó: $ 102.383,56 volvieron a tu cuenta.');
  });

  // AC-011-11
  it('announces status changes politely', () => {
    emit(deposit('PENDING'));
    expect(root().querySelector('mat-card')!.getAttribute('aria-live')).toBe('polite');
  });

  // AC-011-05
  it('FAILED shows the readable reason and "Intentar de nuevo" towards the form with the same account', () => {
    emit(deposit('FAILED', { failureReason: 'INSUFFICIENT_FUNDS' }), true);

    expect(chip()).toContain('Rechazado');
    expect(text()).toContain('Saldo insuficiente');
    const retry = Array.from(root().querySelectorAll('a')).find((a) => (a.textContent ?? '').includes('Intentar de nuevo'))!;
    expect(retry.getAttribute('href')).toBe('/fixed-deposits/new?account=0000000001');
    expect(text()).not.toContain('INSUFFICIENT_FUNDS');
  });

  it('FAILED with a reason the app does not know never shows a raw technical text', () => {
    emit(deposit('FAILED', { failureReason: null }), true);

    expect(text()).toContain('El plazo fijo no se pudo constituir.');
  });

  // AC-011-05
  it('REQUIRES_ATTENTION shows a neutral message and no technical reason', () => {
    emit(deposit('REQUIRES_ATTENTION', { failureReason: 'PAYOUT_REJECTED' }), true);

    expect(chip()).toContain('En revisión');
    expect(text()).toContain('Estamos revisando este plazo fijo. Tu dinero está seguro.');
    expect(text()).not.toContain('PAYOUT_REJECTED');
    expect(root().querySelector('.hb-form-error')).toBeNull();
  });

  // AC-011-05
  it('polls while PENDING or MATURING and ACTIVE has a refresh button that polls again', () => {
    emit(deposit('MATURING'));
    expect(component.polling()).toBeTrue();
    expect(button('Actualizar')).toBeUndefined();

    emit(deposit('ACTIVE'), true);
    expect(component.polling()).toBeFalse();
    expect(button('Actualizar')).toBeDefined();

    button('Actualizar')!.click();
    fixture.detectChanges();
    expect(polls.length).toBe(2);
    expect(component.polling()).toBeTrue();
    expect(chip()).toContain('Vigente'); // the loaded deposit stays on screen while polling again
  });

  // AC-011-05
  it('after the 30 s of polling (the service completes) it stops, says so and offers "Actualizar"', () => {
    emit(deposit('PENDING'));
    polls[0].complete();
    fixture.detectChanges();

    expect(component.polling()).toBeFalse();
    expect(text()).toContain('Esto está tardando más de lo normal');
    expect(button('Actualizar')).toBeDefined();
  });

  it('stops polling when the user leaves the screen', () => {
    emit(deposit('PENDING'));
    fixture.destroy();
    expect(unsubscribed).toBe(1);
  });

  // AC-011-08
  it('404 FIXED_DEPOSIT_NOT_FOUND shows "No encontramos ese plazo fijo" and a link to the list', () => {
    polls[0].error(new HttpErrorResponse({ status: 404, error: { errorCode: 'FIXED_DEPOSIT_NOT_FOUND', status: 404, title: '', type: '', detail: '' } }));
    fixture.detectChanges();

    expect(text()).toContain('No encontramos ese plazo fijo');
    const link = Array.from(root().querySelectorAll('a')).filter((a) => a.getAttribute('href') === '/fixed-deposits');
    expect(link.length).toBeGreaterThan(0);
    expect(button('Reintentar')).toBeUndefined();
  });

  // AC-011-08
  it('another load error shows the message of its errorCode with retry', () => {
    polls[0].error(new HttpErrorResponse({ status: 503, error: { errorCode: 'SERVICE_UNAVAILABLE', status: 503, title: 'x', type: '', detail: 'y' } }));
    fixture.detectChanges();

    expect(text()).toContain('El servicio no está disponible');
    button('Reintentar')!.click();
    fixture.detectChanges();
    expect(polls.length).toBe(2);
  });

  it('a polling error after the deposit was loaded keeps it on screen with a retry', () => {
    emit(deposit('PENDING'));
    polls[0].error(new HttpErrorResponse({ status: 503, error: { errorCode: 'SERVICE_UNAVAILABLE', status: 503, title: '', type: '', detail: '' } }));
    fixture.detectChanges();

    expect(chip()).toContain('Procesando…');
    expect(text()).toContain('No pudimos actualizar el estado.');
    expect(button('Reintentar')).toBeDefined();
  });
});
