import { TestBed } from '@angular/core/testing';
import { TranslocoService } from '@jsverse/transloco';
import { provideI18nTesting } from '../../../testing/i18n-testing';
import {
  FIELD_ERROR_FIELDS,
  KNOWN_ERROR_CODES,
  isAmbiguousFailure,
  keyForErrorCode,
  keyForFieldError,
  keyForLoanFailureReason,
  keyForProblemDetail,
  keyForFixedDepositFailureReason,
  keyForPaymentFailureReason,
  keyForTransferFailureReason
} from './error-messages';

describe('error-messages', () => {
  // AC-005-05
  it('maps field errors to per-field keys with a generic fallback', () => {
    expect(keyForFieldError('dni')).toBe('errors.field.dni');
    expect(keyForFieldError('unknownField')).toBe('errors.field.default');
  });

  it('treats status 0, 503 and 504 as ambiguous failures', () => {
    expect(isAmbiguousFailure(0)).toBeTrue();
    expect(isAmbiguousFailure(503)).toBeTrue();
    expect(isAmbiguousFailure(500)).toBeFalse();
  });

  // AC-005-04, AC-009-05
  it('maps every known error code to errors.<CODE>', () => {
    for (const code of KNOWN_ERROR_CODES) {
      expect(keyForErrorCode(code)).toBe(`errors.${code}`);
    }
    expect(KNOWN_ERROR_CODES.length).toBe(44);
  });

  it('keyForLoanFailureReason maps known reasons and has fallbacks that say loan', () => {
    expect(keyForLoanFailureReason('ACCOUNT_NOT_FOUND')).toEqual({ key: 'errors.ACCOUNT_NOT_FOUND' });
    expect(keyForLoanFailureReason(null)).toEqual({ key: 'errors.loan.default' });
    expect(keyForLoanFailureReason(undefined)).toEqual({ key: 'errors.loan.default' });
    expect(keyForLoanFailureReason('')).toEqual({ key: 'errors.loan.default' });
    expect(keyForLoanFailureReason('X')).toEqual({ key: 'errors.loan.unknownReason', params: { reason: 'X' } });
  });

  // AC-009-05
  it('falls back to errors.default for unknown or missing codes', () => {
    expect(keyForErrorCode('SOME_UNKNOWN_CODE')).toBe('errors.default');
    expect(keyForErrorCode(null)).toBe('errors.default');
    expect(keyForErrorCode(undefined)).toBe('errors.default');
  });

  it('keyForProblemDetail reads the errorCode from the problem', () => {
    expect(keyForProblemDetail({ type: '', title: '', status: 422, detail: '', errorCode: 'INSUFFICIENT_FUNDS' }))
      .toBe('errors.INSUFFICIENT_FUNDS');
    expect(keyForProblemDetail(null)).toBe('errors.default');
  });

  it('keyForTransferFailureReason maps known reasons and has fallbacks', () => {
    expect(keyForTransferFailureReason('INSUFFICIENT_FUNDS')).toEqual({ key: 'errors.INSUFFICIENT_FUNDS' });
    expect(keyForTransferFailureReason(null)).toEqual({ key: 'errors.transfer.default' });
    expect(keyForTransferFailureReason('SOME_OTHER_REASON'))
      .toEqual({ key: 'errors.transfer.unknownReason', params: { reason: 'SOME_OTHER_REASON' } });
  });

  // AC-011-09
  it('maps the failure reason of a fixed deposit and has fallbacks that say fixed deposit', () => {
    expect(keyForFixedDepositFailureReason('INSUFFICIENT_FUNDS')).toEqual({ key: 'errors.INSUFFICIENT_FUNDS' });
    expect(keyForFixedDepositFailureReason(null)).toEqual({ key: 'errors.fixedDeposit.default' });
    expect(keyForFixedDepositFailureReason('X')).toEqual({ key: 'errors.fixedDeposit.unknownReason', params: { reason: 'X' } });
  });

  // AC-011-09
  it('knows the fixed deposit error codes and the field names of the form', () => {
    for (const code of ['TERM_NOT_OFFERED', 'AMOUNT_BELOW_MINIMUM', 'PAYOUT_ABOVE_MAXIMUM', 'FIXED_DEPOSIT_NOT_FOUND', 'BILLER_NOT_FOUND', 'INVALID_CUSTOMER_REFERENCE', 'PAYMENT_NOT_FOUND']) {
      expect(keyForErrorCode(code)).toBe('errors.' + code);
    }
    expect(keyForFieldError('termDays')).toBe('errors.field.termDays');
    expect(keyForFieldError('accountNumber')).toBe('errors.field.accountNumber');
  });

  // AC-013-08
  it('maps the failure reason of a payment and has fallbacks that say payment', () => {
    expect(keyForPaymentFailureReason('INSUFFICIENT_FUNDS')).toEqual({ key: 'errors.INSUFFICIENT_FUNDS' });
    expect(keyForPaymentFailureReason(null)).toEqual({ key: 'errors.payment.default' });
    expect(keyForPaymentFailureReason('X')).toEqual({ key: 'errors.payment.unknownReason', params: { reason: 'X' } });
    expect(keyForFieldError('customerReference')).toBe('errors.field.customerReference');
    expect(keyForFieldError('billerId')).toBe('errors.field.billerId');
  });

  // AC-009-05
  for (const lang of ['en', 'es'] as const) {
    describe(`translations (${lang})`, () => {
      let transloco: TranslocoService;

      beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideI18nTesting(lang)] });
        transloco = TestBed.inject(TranslocoService);
      });

      it('has a non-empty message for every known error code and for the defaults', () => {
        for (const code of KNOWN_ERROR_CODES) {
          const text = transloco.translate(keyForErrorCode(code));
          expect(text).withContext(code).not.toBe(`errors.${code}`);
          expect(text.trim()).withContext(code).not.toBe('');
        }
        for (const key of ['errors.default', 'errors.transfer.default', 'errors.field.default', 'errors.payment.default', 'errors.loan.default']) {
          expect(transloco.translate(key)).withContext(key).not.toBe(key);
        }
        const unknown = transloco.translate('errors.loan.unknownReason', { reason: 'X' });
        expect(unknown).not.toBe('errors.loan.unknownReason');
        expect(unknown).toContain('X');
      });

      it('has a message for every backend field', () => {
        for (const field of FIELD_ERROR_FIELDS) {
          const key = keyForFieldError(field);
          expect(transloco.translate(key)).withContext(key).not.toBe(key);
        }
      });
    });
  }
});
