import { entryTypeLabel } from './account-labels';

describe('entryTypeLabel', () => {
  it('maps every backend entry type to Spanish', () => {
    expect(entryTypeLabel('DEPOSIT')).toBe('Depósito');
    expect(entryTypeLabel('WITHDRAWAL')).toBe('Retiro');
    expect(entryTypeLabel('TRANSFER_IN')).toBe('Transferencia recibida');
    expect(entryTypeLabel('TRANSFER_OUT')).toBe('Transferencia enviada');
    expect(entryTypeLabel('TRANSFER_REVERSAL')).toBe('Devolución de transferencia');
  });

  it('never leaks an unknown raw value', () => {
    expect(entryTypeLabel('SOMETHING_NEW')).toBe('Movimiento');
  });
});
