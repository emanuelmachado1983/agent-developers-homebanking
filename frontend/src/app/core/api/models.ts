/**
 * API models. Must match the backend specs exactly (SPEC-001 to SPEC-004).
 * Money amounts are always strings, never numbers: they are never used for arithmetic,
 * only formatted for display via the `money` pipe.
 */

// ---------- Common ----------

export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface FieldError {
  field: string;
  message: string;
}

export interface ProblemDetail {
  type: string;
  title: string;
  status: number;
  detail: string;
  errorCode: string;
  errors?: FieldError[];
}

// ---------- Users (SPEC-001) ----------

export interface RegisterRequest {
  email: string;
  fullName: string;
  dni: string;
  password: string;
}

export interface RegisterResponse {
  id: string;
  email: string;
  fullName: string;
  registeredAt: string;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface LoginResponse {
  accessToken: string;
  tokenType: string;
  expiresIn: number;
}

export interface UserMeResponse {
  id: string;
  email: string;
  fullName: string;
  registeredAt: string;
}

// ---------- Accounts (SPEC-003) ----------

export type AccountType = 'CAJA_AHORRO' | 'CUENTA_CORRIENTE';
export type Currency = 'ARS' | 'USD';
export type AccountStatus = 'ACTIVE';

export interface AccountResponse {
  accountNumber: string;
  type: AccountType;
  currency: Currency;
  balance: string;
  status: AccountStatus;
  openedAt: string;
}

export interface OpenAccountRequest {
  type: AccountType;
  currency: Currency;
}

export type LedgerEntryType = 'DEPOSIT' | 'WITHDRAWAL' | 'TRANSFER_IN' | 'TRANSFER_OUT' | 'TRANSFER_REVERSAL';

export interface LedgerEntryResponse {
  id: string;
  entryType: LedgerEntryType;
  amount: string;
  balanceAfter: string;
  description: string | null;
  reference: string | null;
  recordedAt: string;
}

export interface MoneyMovementRequest {
  amount: string;
  description?: string;
}

// ---------- Transfers (SPEC-004) ----------

export type TransferStatus = 'PENDING' | 'DEBITED' | 'COMPENSATING' | 'COMPLETED' | 'FAILED' | 'REQUIRES_ATTENTION';

export const TRANSFER_FINAL_STATES: readonly TransferStatus[] = ['COMPLETED', 'FAILED', 'REQUIRES_ATTENTION'];

export interface CreateTransferRequest {
  sourceAccountNumber: string;
  destinationAccountNumber: string;
  amount: string;
  description?: string;
}

export interface CreateTransferResponse {
  id: string;
  status: TransferStatus;
}

export interface TransferResponse {
  id: string;
  sourceAccountNumber: string;
  destinationAccountNumber: string;
  amount: string;
  currency: Currency;
  description: string | null;
  status: TransferStatus;
  failureReason: string | null;
  createdAt: string;
  updatedAt: string;
}

// ---------- Movements (SPEC-006) ----------

export type MovementDirection = 'CREDIT' | 'DEBIT';
export type MovementTransferStatus = 'IN_PROGRESS' | 'COMPLETED' | 'FAILED';

export interface MovementTransferInfo {
  transferId: string;
  /** `null` while the other side of the transfer is not known yet. */
  counterpartyAccountNumber: string | null;
  status: MovementTransferStatus;
}

export interface MovementResponse {
  entryId: string;
  accountNumber: string;
  /** `null` while the read model has not received the account yet. */
  accountType: AccountType | null;
  currency: Currency;
  entryType: LedgerEntryType;
  direction: MovementDirection;
  amount: string;
  balanceAfter: string;
  description: string | null;
  recordedAt: string;
  /** `null` for DEPOSIT / WITHDRAWAL. */
  transfer: MovementTransferInfo | null;
}

export interface MovementCurrencyTotals {
  currency: Currency;
  credits: string;
  debits: string;
  /** credits − debits, as returned by the API; may start with "-". */
  net: string;
  count: number;
}

export interface MovementSummaryResponse {
  totals: MovementCurrencyTotals[];
}
