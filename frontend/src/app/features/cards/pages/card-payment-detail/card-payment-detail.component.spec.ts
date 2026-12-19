import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { Subject, finalize, of } from 'rxjs';
import { CardPaymentResponse, CardPaymentStatus } from '../../../../core/api/models';
import { card, cardPayment } from '../../../../../testing/card-fixtures';
import { provideI18nTesting } from '../../../../../testing/i18n-testing';
import { AccountsService } from '../../../accounts/services/accounts.service';
import { CardsService } from '../../services/cards.service';
import { CardPaymentDetailComponent } from './card-payment-detail.component';

describe('CardPaymentDetailComponent', () => {
  let fixture: ComponentFixture<CardPaymentDetailComponent>;
  let polls: Subject<CardPaymentResponse>[];
  let unsubscribed: number;
  let pollSpy: jasmine.Spy;
  let service: { pollWhileInProgress: jasmine.Spy; knownStatus: jasmine.Spy; loadCard: jasmine.Spy };

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function text(): string {
    return (root().textContent ?? '').replace(/ /g, ' ').replace(/\s+/g, ' ');
  }

  function chip(): string {
    return (root().querySelector('app-card-payment-status-chip')?.textContent ?? '').trim();
  }

  function emit(value: CardPaymentResponse, complete = false): void {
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

  function create(): void {
    fixture = TestBed.createComponent(CardPaymentDetailComponent);
    fixture.detectChanges();
  }

  beforeEach(() => {
    polls = [];
    unsubscribed = 0;
    pollSpy = jasmine.createSpy('pollWhileInProgress').and.callFake(() => {
      const subject = new Subject<CardPaymentResponse>();
      polls.push(subject);
      return subject.pipe(finalize(() => unsubscribed++));
    });
    service = {
      pollWhileInProgress: pollSpy,
      knownStatus: jasmine.createSpy('knownStatus').and.returnValue('ACTIVE'),
      loadCard: jasmine.createSpy('loadCard').and.returnValue(of(card()))
    };
    TestBed.configureTestingModule({
      imports: [CardPaymentDetailComponent, NoopAnimationsModule],
      providers: [
        provideI18nTesting('es'),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: 'cp-1' }) } } },
        { provide: CardsService, useValue: service },
        {
          provide: AccountsService,
          useValue: { list: () => of([{ accountNumber: '0000000001', type: 'CAJA_AHORRO', currency: 'ARS', balance: '1.00', status: 'ACTIVE', openedAt: '' }]) }
        }
      ]
    });
  });

  // AC-017-08
  it('shows a loading state until the first answer and starts polling the payment of the URL', () => {
    create();
    expect(text()).toContain('Buscando tu pago');
    expect(root().querySelector('.hb-skeleton')).not.toBeNull();
    expect(pollSpy).toHaveBeenCalledOnceWith('cp-1');
  });

  // AC-017-08
  it('shows the chip of every status with its label', () => {
    create();
    const labels: Record<CardPaymentStatus, string> = {
      PENDING: 'Procesando…',
      COMPLETED: 'Acreditado',
      FAILED: 'Rechazado',
      REQUIRES_ATTENTION: 'En revisión'
    };
    for (const [status, label] of Object.entries(labels)) {
      emit(cardPayment(status as CardPaymentStatus));
      expect(chip()).withContext(status).toContain(label);
    }
  });

  it('shows the amount, the account with its type and the dates', () => {
    create();
    emit(cardPayment('COMPLETED', { completedAt: '2026-12-14T10:00:05Z' }));
    expect(text()).toContain('$ 11.500,00');
    expect(text()).toContain('Caja de ahorro · ARS · 0000 000 001');
    expect(text()).toContain('Solicitado');
    expect(text()).toContain('Acreditado el');
  });

  // AC-017-08
  it('PENDING shows a spinner and the polling in progress; COMPLETED ends it and says it is done', () => {
    create();
    emit(cardPayment('PENDING'));
    expect(root().querySelector('mat-spinner')).not.toBeNull();
    expect(root().querySelector('mat-card')!.getAttribute('aria-live')).toBe('polite');

    emit(cardPayment('COMPLETED'), true);
    expect(root().querySelector('mat-spinner')).toBeNull();
    expect(text()).toContain('¡Listo! Registramos tu pago.');
    expect(root().querySelector('a[href="/cards"]')).not.toBeNull();
    expect(text()).not.toContain('Tu tarjeta ya está habilitada');
  });

  // AC-017-08
  it('when the card was BLOCKED and is ACTIVE after the payment, says it can be used again', () => {
    service.knownStatus.and.returnValue('BLOCKED');
    service.loadCard.and.returnValue(of(card({ status: 'ACTIVE' })));
    create();
    emit(cardPayment('PENDING'));
    emit(cardPayment('COMPLETED'), true);

    expect(service.loadCard).toHaveBeenCalledTimes(1);
    expect(text()).toContain('Tu tarjeta ya está habilitada para compras');
  });

  it('when the card is still BLOCKED after the payment, does not say it is enabled', () => {
    service.knownStatus.and.returnValue('BLOCKED');
    service.loadCard.and.returnValue(of(card({ status: 'BLOCKED' })));
    create();
    emit(cardPayment('COMPLETED'), true);
    expect(text()).not.toContain('Tu tarjeta ya está habilitada');
  });

  // AC-017-08
  it('FAILED shows the readable reason and "Intentar de nuevo" with the same account', () => {
    create();
    emit(cardPayment('FAILED', { failureReason: 'INSUFFICIENT_FUNDS' }), true);

    expect(text()).toContain('Saldo insuficiente');
    const retry = Array.from(root().querySelectorAll('a')).find((a) => a.textContent?.includes('Intentar de nuevo'))!;
    expect(retry.getAttribute('href')).toBe('/cards/pay?account=0000000001');
  });

  it('REQUIRES_ATTENTION shows the neutral message', () => {
    create();
    emit(cardPayment('REQUIRES_ATTENTION'), true);
    expect(text()).toContain('Estamos revisando este pago');
  });

  // AC-017-08
  it('after the polling ends with the payment still PENDING, offers "Actualizar" and polls again on click', () => {
    create();
    emit(cardPayment('PENDING'), true);

    expect(text()).toContain('Está tardando más de lo normal');
    const refresh = Array.from(root().querySelectorAll('button')).find((b) => b.textContent?.includes('Actualizar'))!;
    refresh.click();
    fixture.detectChanges();
    expect(pollSpy).toHaveBeenCalledTimes(2);
  });

  // AC-017-08
  it('stops polling when the user leaves the screen', () => {
    create();
    emit(cardPayment('PENDING'));
    fixture.destroy();
    expect(unsubscribed).toBe(1);
  });

  // AC-017-11
  it('404 CARD_PAYMENT_NOT_FOUND shows a message and a link to the card', () => {
    create();
    fail(new HttpErrorResponse({ status: 404, error: { errorCode: 'CARD_PAYMENT_NOT_FOUND' } }));
    expect(text()).toContain('No encontramos ese pago');
    expect(root().querySelector('a[href="/cards"]')).not.toBeNull();
  });

  it('another error shows a readable message and "Reintentar"', () => {
    create();
    fail(new HttpErrorResponse({ status: 500, error: { errorCode: 'INTERNAL_ERROR' } }));
    expect(root().querySelector('[role="alert"]')).not.toBeNull();
    Array.from(root().querySelectorAll('button')).find((b) => b.textContent?.includes('Reintentar'))!.click();
    expect(pollSpy).toHaveBeenCalledTimes(2);
  });

  it('after a polling error with a loaded PENDING payment, shows "Reintentar" and not "Actualizar"', () => {
    create();
    emit(cardPayment('PENDING'));
    fail(new HttpErrorResponse({ status: 500, error: { errorCode: 'INTERNAL_ERROR' } }));
    const labels = Array.from(root().querySelectorAll('button')).map((b) => b.textContent ?? '');
    expect(labels.some((l) => l.includes('Reintentar'))).toBeTrue();
    expect(labels.some((l) => l.includes('Actualizar'))).toBeFalse();
  });
});
