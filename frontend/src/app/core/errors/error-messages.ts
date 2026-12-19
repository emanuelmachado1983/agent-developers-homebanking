import { ProblemDetail } from '../api/models';

/**
 * Backend `errorCode`s that have a translation (`errors.<CODE>` in en.json and es.json): the ones of the specs plus the
 * generic ones the services return. Keep in sync with the errorCode table in docs/CONVENTIONS.md.
 */
export const KNOWN_ERROR_CODES = [
  'VALIDATION_ERROR',
  'UNAUTHORIZED',
  'NOT_FOUND',
  'USER_NOT_FOUND',
  'ACCOUNT_NOT_FOUND',
  'DESTINATION_NOT_FOUND',
  'TRANSFER_NOT_FOUND',
  'EMAIL_ALREADY_EXISTS',
  'DNI_ALREADY_EXISTS',
  'ACCOUNT_ALREADY_EXISTS',
  'INSUFFICIENT_FUNDS',
  'SAME_ACCOUNT',
  'CURRENCY_MISMATCH',
  'NOT_ACCOUNT_OWNER',
  'SERVICE_UNAVAILABLE',
  'BAD_REQUEST',
  'METHOD_NOT_ALLOWED',
  'NOT_ACCEPTABLE',
  'UNSUPPORTED_MEDIA_TYPE',
  'INTERNAL_ERROR',
  'TERM_NOT_OFFERED',
  'AMOUNT_BELOW_MINIMUM',
  'PAYOUT_ABOVE_MAXIMUM',
  'FIXED_DEPOSIT_NOT_FOUND',
  'BILLER_NOT_FOUND',
  'INVALID_CUSTOMER_REFERENCE',
  'PAYMENT_NOT_FOUND',
  'AMOUNT_ABOVE_MAXIMUM',
  'CURRENCY_NOT_SUPPORTED',
  'ACTIVE_LOAN_EXISTS',
  'LOAN_NOT_FOUND',
  'ARS_ACCOUNT_REQUIRED',
  'CARD_ALREADY_EXISTS',
  'CARD_NOT_FOUND',
  'MERCHANT_NOT_FOUND',
  'INSTALLMENTS_NOT_OFFERED',
  'AMOUNT_TOO_LOW_FOR_INSTALLMENTS',
  'CARD_BLOCKED',
  'INSUFFICIENT_CREDIT',
  'STATEMENT_NOT_FOUND',
  'PAYMENT_IN_PROGRESS',
  'NOTHING_TO_PAY',
  'PAYMENT_EXCEEDS_BALANCE',
  'CARD_PAYMENT_NOT_FOUND'
] as const;

export type KnownErrorCode = (typeof KNOWN_ERROR_CODES)[number];

export const DEFAULT_ERROR_KEY = 'errors.default';

/** A translation key with its Transloco params. */
export interface TranslationRef {
  key: string;
  params?: Record<string, string | number>;
}

function isKnownErrorCode(code: string): code is KnownErrorCode {
  return (KNOWN_ERROR_CODES as readonly string[]).includes(code);
}

/**
 * Single place that maps the backend `errorCode` to a translation key (`errors.<CODE>`, or `errors.default`).
 * The backend `title`/`detail` are never shown.
 */
export function keyForErrorCode(errorCode: string | undefined | null): string {
  return errorCode && isKnownErrorCode(errorCode) ? `errors.${errorCode}` : DEFAULT_ERROR_KEY;
}

export function keyForProblemDetail(problem: ProblemDetail | null | undefined): string {
  return keyForErrorCode(problem?.errorCode);
}

/** Maps a failure reason stored on a transfer (e.g. INSUFFICIENT_FUNDS) to a translation. */
export function keyForTransferFailureReason(reason: string | null | undefined): TranslationRef {
  if (!reason) {
    return { key: 'errors.transfer.default' };
  }
  if (isKnownErrorCode(reason)) {
    return { key: `errors.${reason}` };
  }
  return { key: 'errors.transfer.unknownReason', params: { reason } };
}

/** Maps the rejection reason stored on a failed fixed deposit (e.g. INSUFFICIENT_FUNDS) to a translation. */
export function keyForFixedDepositFailureReason(reason: string | null | undefined): TranslationRef {
  if (!reason) {
    return { key: 'errors.fixedDeposit.default' };
  }
  if (isKnownErrorCode(reason)) {
    return { key: `errors.${reason}` };
  }
  return { key: 'errors.fixedDeposit.unknownReason', params: { reason } };
}

/** Maps the rejection reason stored on a failed payment (e.g. INSUFFICIENT_FUNDS) to a translation. */
export function keyForPaymentFailureReason(reason: string | null | undefined): TranslationRef {
  if (!reason) {
    return { key: 'errors.payment.default' };
  }
  if (isKnownErrorCode(reason)) {
    return { key: `errors.${reason}` };
  }
  return { key: 'errors.payment.unknownReason', params: { reason } };
}

/** Maps the rejection reason stored on a failed loan disbursement (e.g. ACCOUNT_NOT_FOUND) to a translation. */
export function keyForLoanFailureReason(reason: string | null | undefined): TranslationRef {
  if (!reason) {
    return { key: 'errors.loan.default' };
  }
  if (isKnownErrorCode(reason)) {
    return { key: `errors.${reason}` };
  }
  return { key: 'errors.loan.unknownReason', params: { reason } };
}

/** Fields the backend reports in `errors[]`; each has `errors.field.<field>`. */
const FIELD_ERROR_NAMES = [
  'email',
  'fullName',
  'dni',
  'password',
  'amount',
  'description',
  'sourceAccountNumber',
  'destinationAccountNumber',
  'accountNumber',
  'termDays',
  'billerId',
  'customerReference',
  'termMonths',
  'merchantId',
  'installments'
] as const;

/**
 * Per-field key for backend `errors[]` entries. The backend text (Bean Validation, English) is never shown raw: we map
 * by field name and fall back to a generic message.
 */
export function keyForFieldError(field: string): string {
  return (FIELD_ERROR_NAMES as readonly string[]).includes(field) ? `errors.field.${field}` : 'errors.field.default';
}

/** The field names that have their own `errors.field.*` text (used by the translation tests). */
export const FIELD_ERROR_FIELDS: readonly string[] = FIELD_ERROR_NAMES;

/** True when the status means the request may or may not have reached the backend (network down, 503, 504). */
export function isAmbiguousFailure(status: number): boolean {
  return status === 0 || status === 503 || status === 504;
}
