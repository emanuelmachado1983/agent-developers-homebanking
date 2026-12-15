import { LOAN_ACTIVE_STATES, LOAN_PROGRESS_STATES, LoanResponse, LoanStatus } from '../../core/api/models';

/** Progress (paid installments, outstanding principal, next installment) only for these statuses (D-015-03). */
export function showsProgress(status: LoanStatus): boolean {
  return (LOAN_PROGRESS_STATES as readonly string[]).includes(status);
}

/** The loan blocks taking another one (PENDING, ACTIVE or REQUIRES_ATTENTION). */
export function isActiveLoan(loan: Pick<LoanResponse, 'status'>): boolean {
  return (LOAN_ACTIVE_STATES as readonly string[]).includes(loan.status);
}
