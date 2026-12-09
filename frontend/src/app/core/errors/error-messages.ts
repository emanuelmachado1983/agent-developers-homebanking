import { ProblemDetail } from '../api/models';

/**
 * Single place that maps backend `errorCode` to a readable Spanish message.
 * Keep in sync with the errorCode table in docs/CONVENTIONS.md and the specs.
 */
const ERROR_MESSAGES: Record<string, string> = {
  VALIDATION_ERROR: 'Revisá los datos ingresados.',
  UNAUTHORIZED: 'El email o la contraseña son incorrectos.',
  NOT_FOUND: 'No encontramos lo que buscabas.',
  USER_NOT_FOUND: 'No encontramos el usuario.',
  ACCOUNT_NOT_FOUND: 'No encontramos esa cuenta.',
  DESTINATION_NOT_FOUND: 'No encontramos la cuenta de destino.',
  TRANSFER_NOT_FOUND: 'No encontramos esa transferencia.',
  EMAIL_ALREADY_EXISTS: 'Ya existe una cuenta registrada con ese email.',
  DNI_ALREADY_EXISTS: 'Ya existe una cuenta registrada con ese DNI.',
  ACCOUNT_ALREADY_EXISTS: 'Ya tenés una cuenta con ese tipo y moneda.',
  INSUFFICIENT_FUNDS: 'Saldo insuficiente.',
  SAME_ACCOUNT: 'La cuenta de origen y destino no pueden ser la misma.',
  CURRENCY_MISMATCH: 'Las cuentas de origen y destino tienen monedas distintas.',
  NOT_ACCOUNT_OWNER: 'Esa cuenta no te pertenece.',
  SERVICE_UNAVAILABLE: 'El servicio no está disponible en este momento. Probá de nuevo en un rato.'
};

const DEFAULT_MESSAGE = 'Ocurrió un error inesperado. Probá de nuevo.';

export function messageForErrorCode(errorCode: string | undefined | null): string {
  if (!errorCode) {
    return DEFAULT_MESSAGE;
  }
  return ERROR_MESSAGES[errorCode] ?? DEFAULT_MESSAGE;
}

export function messageForProblemDetail(problem: ProblemDetail | null | undefined): string {
  if (!problem) {
    return DEFAULT_MESSAGE;
  }
  return messageForErrorCode(problem.errorCode);
}

/** Maps a failure reason stored on a transfer (e.g. INSUFFICIENT_FUNDS) to plain Spanish. */
export function messageForTransferFailureReason(reason: string | null | undefined): string {
  if (!reason) {
    return 'La transferencia no se pudo completar.';
  }
  return ERROR_MESSAGES[reason] ?? `La transferencia no se pudo completar (${reason}).`;
}
