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
  | 'PAYMENT_DEBIT'
  | 'LOAN_DISBURSEMENT'
  | 'LOAN_INSTALLMENT'
  | 'CARD_PAYMENT';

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
  /** Id of the loan for LOAN_* entries, `null` otherwise. */
  loanId: string | null;
  /** Id of the card payment for CARD_PAYMENT entries, `null` otherwise. */
  cardPaymentId: string | null;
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

// ---------- Loans (SPEC-014) ----------

export type LoanStatus = 'PENDING' | 'ACTIVE' | 'PAID_OFF' | 'FAILED' | 'REQUIRES_ATTENTION';

/** Statuses in which progress (paid installments, outstanding principal, next installment) is shown (D-015-03). */
export const LOAN_PROGRESS_STATES: readonly LoanStatus[] = ['ACTIVE', 'PAID_OFF', 'REQUIRES_ATTENTION'];

/** Statuses of a loan that block taking another one (SPEC-014 rule 6). */
export const LOAN_ACTIVE_STATES: readonly LoanStatus[] = ['PENDING', 'ACTIVE', 'REQUIRES_ATTENTION'];

export type InstallmentStatus = 'SCHEDULED' | 'COLLECTING' | 'OVERDUE' | 'PAID';

export interface LoanRate {
  termMonths: number;
  /** TNA in percent, a string with 2 decimals (for example "65.00"). */
  annualRate: string;
}

export interface LoanOfferResponse {
  currency: Currency;
  terms: number[];
  rates: LoanRate[];
  minimumAmount: string;
  maximumAmount: string;
}

/** A row of the simulated schedule (`GET /api/loans/quote`). */
export interface LoanQuoteInstallment {
  number: number;
  amount: string;
  principal: string;
  interest: string;
  balanceAfter: string;
}

export interface LoanQuoteResponse {
  currency: Currency;
  amount: string;
  termMonths: number;
  annualRate: string;
  installmentAmount: string;
  totalInterest: string;
  totalAmount: string;
  installments: LoanQuoteInstallment[];
}

export interface CreateLoanRequest {
  accountNumber: string;
  amount: string;
  termMonths: number;
}

export interface CreateLoanResponse {
  id: string;
  status: LoanStatus;
}

export interface LoanInstallment {
  number: number;
  amount: string;
  principal: string;
  interest: string;
  balanceAfter: string;
  /** `null` until the loan is disbursed. */
  dueAt: string | null;
  status: InstallmentStatus;
  /** `true` when `OVERDUE`, or not `PAID` and past its due date. */
  overdue: boolean;
  attempts: number;
  lastFailureReason: string | null;
  paidAt: string | null;
}

export interface LoanResponse {
  id: string;
  accountNumber: string;
  currency: Currency;
  /** The principal. */
  amount: string;
  termMonths: number;
  annualRate: string;
  installmentAmount: string;
  totalInterest: string;
  totalAmount: string;
  status: LoanStatus;
  failureReason: string | null;
  createdAt: string;
  disbursedAt: string | null;
  paidOffAt: string | null;
  updatedAt: string;
  paidInstallments: number;
  outstandingPrincipal: string;
  nextInstallment: LoanInstallment | null;
  /** Absent in the items of the list. */
  installments?: LoanInstallment[];
}

// ---------- Cards (SPEC-016) ----------

export type CardStatus = 'ACTIVE' | 'BLOCKED';

export interface CardLastStatement {
  number: number;
  closingAt: string;
  dueAt: string;
  totalBalance: string;
  minimumPayment: string;
  paidSinceClosing: string;
  outstanding: string;
  minimumCovered: boolean;
}

export interface CardResponse {
  id: string;
  last4: string;
  currency: 'ARS';
  status: CardStatus;
  creditLimit: string;
  debt: string;
  availableCredit: string;
  unbilledAmount: string;
  issuedAt: string;
  currentPeriodStart: string;
  nextClosingAt: string;
  /** `null` before the first closing. */
  lastStatement: CardLastStatement | null;
}

export interface CardsListResponse {
  items: CardResponse[];
}

/** Normally a `MerchantCategory`; typed as string because the frontend must survive a category it doesn't know. */
export type MerchantCategory =
  | 'SUPERMARKET'
  | 'ELECTRONICS'
  | 'FUEL'
  | 'RESTAURANT'
  | 'CLOTHING'
  | 'TRAVEL'
  | 'ENTERTAINMENT'
  | 'HEALTH';

export interface Merchant {
  id: string;
  /** A proper noun: never translated. */
  name: string;
  category: string;
}

export interface MerchantsResponse {
  merchants: Merchant[];
}

export interface CreatePurchaseRequest {
  merchantId: string;
  amount: string;
  installments: number;
}

export interface PurchaseInstallmentRow {
  number: number;
  amount: string;
  /** `null` until the installment is billed in a statement. */
  statementNumber: number | null;
}

export interface PurchaseResponse {
  id: string;
  merchantId: string;
  merchantName: string;
  merchantCategory: string;
  amount: string;
  installments: number;
  createdAt: string;
  installmentRows: PurchaseInstallmentRow[];
}

export interface PurchaseListItem extends PurchaseResponse {
  billedInstallments: number;
}

export type StatementLineType = 'INSTALLMENT' | 'PAYMENT' | 'INTEREST';

export interface StatementLine {
  type: StatementLineType;
  date: string;
  amount: string;
  purchaseId: string | null;
  merchantName: string | null;
  merchantCategory: string | null;
  installmentNumber: number | null;
  installments: number | null;
  paymentId: string | null;
}

export interface StatementResponse {
  cardId: string;
  number: number;
  periodStart: string;
  closingAt: string;
  dueAt: string;
  previousBalance: string;
  payments: string;
  interest: string;
  charges: string;
  totalBalance: string;
  minimumPayment: string;
  /** Present in the detail, absent in the list. */
  lines?: StatementLine[];
}

export type CardPaymentStatus = 'PENDING' | 'COMPLETED' | 'FAILED' | 'REQUIRES_ATTENTION';

/** Statuses that change on their own within seconds: the detail screen polls while it is one of these. */
export const CARD_PAYMENT_IN_PROGRESS_STATES: readonly CardPaymentStatus[] = ['PENDING'];

export interface CreateCardPaymentRequest {
  accountNumber: string;
  amount: string;
}

export interface CreateCardPaymentResponse {
  id: string;
  status: CardPaymentStatus;
}

export interface CardPaymentResponse {
  id: string;
  cardId: string;
  accountNumber: string;
  amount: string;
  status: CardPaymentStatus;
  failureReason: string | null;
  createdAt: string;
  completedAt: string | null;
}
