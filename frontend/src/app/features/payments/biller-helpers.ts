import { Biller } from '../../core/api/models';

/** Categories in the order they are shown; the labels are `payments.categories.<CATEGORY>`. */
export const BILLER_CATEGORY_ORDER: readonly string[] = ['ELECTRICITY', 'WATER', 'GAS', 'PHONE', 'INTERNET', 'TAXES', 'INSURANCE'];

export const OTHER_CATEGORY = 'OTHER';

/** Translation key of a category; a category the frontend doesn't know shows the generic "Other", never a raw key. */
export function categoryKey(category: string | null | undefined): string {
  const known = !!category && BILLER_CATEGORY_ORDER.includes(category);
  return `payments.categories.${known ? category : OTHER_CATEGORY}`;
}

export interface BillerGroup {
  category: string;
  labelKey: string;
  billers: Biller[];
}

/** Groups the catalog by category (known categories first, in a fixed order, then "Other"); keeps the API order inside. */
export function groupBillers(billers: readonly Biller[]): BillerGroup[] {
  const groups = new Map<string, Biller[]>();
  for (const biller of billers) {
    const category = BILLER_CATEGORY_ORDER.includes(biller.category) ? biller.category : OTHER_CATEGORY;
    groups.set(category, [...(groups.get(category) ?? []), biller]);
  }
  return [...BILLER_CATEGORY_ORDER, OTHER_CATEGORY]
    .filter((category) => groups.has(category))
    .map((category) => ({ category, labelKey: `payments.categories.${category}`, billers: groups.get(category) ?? [] }));
}

/**
 * True when the whole trimmed reference matches the biller's pattern (the API's Java regex, never a hard-coded one).
 * A pattern JavaScript can't compile is not blocked here: the backend validates again.
 */
export function matchesReferencePattern(pattern: string, reference: string): boolean {
  try {
    return new RegExp(`^(?:${pattern})$`).test(reference.trim());
  } catch {
    return true;
  }
}
