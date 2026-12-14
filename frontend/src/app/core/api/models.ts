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

export type LedgerEntryType =
  | 'DEPOSIT'
  | 'WITHDRAWAL'
  | 'TRANSFER_IN'
  | 'TRANSFER_OUT'
  | 'TRANSFER_REVERSAL'
  | 'FIXED_DEPOSIT_DEBIT'
  | 'FIXED_DEPOSIT_PAYOUT'
  | 'PAYMENT_DEBIT';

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
  /** Id of the fixed deposit for FIXED_DEPOSIT_* entries, `null` otherwise. */
  fixedDepositId: string | null;
  /** Id of the payment for PAYMENT_DEBIT entries, `null` otherwise. */
  paymentId: string | null;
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

// ---------- Fixed deposits (SPEC-010) ----------

export type FixedDepositStatus = 'PENDING' | 'ACTIVE' | 'MATURING' | 'PAID' | 'FAILED' | 'REQUIRES_ATTENTION';

/** Statuses that change on their own within seconds: the detail screen polls while it is one of these. */
export const FIXED_DEPOSIT_IN_PROGRESS_STATES: readonly FixedDepositStatus[] = ['PENDING', 'MATURING'];

export interface FixedDepositRate {
  currency: Currency;
  termDays: number;
  /** TNA in percent, a string with 2 decimals (for example "29.00"). */
  annualRate: string;
}

export interface FixedDepositLimit {
  currency: Currency;
  minimumAmount: string;
  maximumAmount: string;
}

export interface FixedDepositRatesResponse {
  terms: number[];
  rates: FixedDepositRate[];
  limits: FixedDepositLimit[];
}

export interface FixedDepositQuoteResponse {
  currency: Currency;
  amount: string;
  termDays: number;
  annualRate: string;
  interest: string;
  payoutAmount: string;
  estimatedMaturesAt: string;
}

export interface CreateFixedDepositRequest {
  accountNumber: string;
  amount: string;
  termDays: number;
}

export interface CreateFixedDepositResponse {
  id: string;
  status: FixedDepositStatus;
}

export interface FixedDepositResponse {
  id: string;
  accountNumber: string;
  currency: Currency;
  amount: string;
  termDays: number;
  annualRate: string;
  interest: string;
  payoutAmount: string;
  status: FixedDepositStatus;
  failureReason: string | null;
  createdAt: string;
  constitutedAt: string | null;
  maturesAt: string | null;
  paidAt: string | null;
  updatedAt: string;
}

// ---------- Payments (SPEC-012) ----------

export type BillerCategory = 'ELECTRICITY' | 'WATER' | 'GAS' | 'PHONE' | 'INTERNET' | 'TAXES' | 'INSURANCE';

export type PaymentStatus = 'PENDING' | 'COMPLETED' | 'FAILED' | 'REQUIRES_ATTENTION';

/** Statuses that change on their own within seconds: the detail screen polls while it is one of these. */
export const PAYMENT_IN_PROGRESS_STATES: readonly PaymentStatus[] = ['PENDING'];

export interface Biller {
  id: string;
  /** A proper noun: never translated. */
  name: string;
  /** Normally a `BillerCategory`; typed as string because the frontend must survive a category it doesn't know. */
  category: string;
  currency: Currency;
  /** Java regex that the whole customer reference must match. */
  referencePattern: string;
}

export interface BillersResponse {
  billers: Biller[];
}

export interface CreatePaymentRequest {
  accountNumber: string;
  billerId: string;
  customerReference: string;
  amount: string;
}

export interface CreatePaymentResponse {
  id: string;
  status: PaymentStatus;
}

export interface PaymentResponse {
  id: string;
  accountNumber: string;
  currency: Currency;
  billerId: string;
  billerName: string;
  customerReference: string;
  amount: string;
  status: PaymentStatus;
  failureReason: string | null;
  createdAt: string;
  completedAt: string | null;
  updatedAt: string;
}
