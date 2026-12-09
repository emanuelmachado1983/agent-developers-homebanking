import { messageForErrorCode, messageForProblemDetail, messageForTransferFailureReason } from './error-messages';

describe('error-messages', () => {
  it('maps known error codes to Spanish messages', () => {
    expect(messageForErrorCode('INSUFFICIENT_FUNDS')).toBe('Saldo insuficiente.');
    expect(messageForErrorCode('EMAIL_ALREADY_EXISTS')).toContain('email');
  });

  it('falls back to a default message for unknown or missing codes', () => {
    expect(messageForErrorCode('SOME_UNKNOWN_CODE')).toBe('Ocurrió un error inesperado. Probá de nuevo.');
    expect(messageForErrorCode(null)).toBe('Ocurrió un error inesperado. Probá de nuevo.');
    expect(messageForErrorCode(undefined)).toBe('Ocurrió un error inesperado. Probá de nuevo.');
  });

  it('messageForProblemDetail reads the errorCode from the problem', () => {
    expect(messageForProblemDetail({ type: '', title: '', status: 422, detail: '', errorCode: 'INSUFFICIENT_FUNDS' }))
      .toBe('Saldo insuficiente.');
    expect(messageForProblemDetail(null)).toBe('Ocurrió un error inesperado. Probá de nuevo.');
  });

  it('messageForTransferFailureReason maps known reasons and has a fallback', () => {
    expect(messageForTransferFailureReason('INSUFFICIENT_FUNDS')).toBe('Saldo insuficiente.');
    expect(messageForTransferFailureReason(null)).toBe('La transferencia no se pudo completar.');
    expect(messageForTransferFailureReason('SOME_OTHER_REASON')).toContain('SOME_OTHER_REASON');
  });
});
