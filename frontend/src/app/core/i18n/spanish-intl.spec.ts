import { SpanishPaginatorIntl, SpanishStepperIntl } from './spanish-intl';

describe('Spanish intl', () => {
  it('formats the paginator range in Spanish', () => {
    const intl = new SpanishPaginatorIntl();
    expect(intl.getRangeLabel(0, 20, 1)).toBe('1 – 1 de 1');
    expect(intl.getRangeLabel(0, 20, 0)).toBe('0 de 0');
    expect(intl.itemsPerPageLabel).toContain('página');
  });

  it('translates the stepper labels', () => {
    const intl = new SpanishStepperIntl();
    expect(intl.optionalLabel).toBe('Opcional');
    expect(intl.completedLabel).toBe('Completado');
    expect(intl.editableLabel).toBe('Editable');
  });
});
