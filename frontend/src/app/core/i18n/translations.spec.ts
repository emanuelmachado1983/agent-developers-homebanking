import { EN_TRANSLATIONS, ES_TRANSLATIONS } from '../../../testing/i18n-testing';

/** Every leaf of a translation tree as `a.b.c` -> value. */
function leaves(tree: Record<string, unknown>, prefix = ''): Map<string, unknown> {
  const result = new Map<string, unknown>();
  for (const [key, value] of Object.entries(tree)) {
    const path = prefix ? `${prefix}.${key}` : key;
    if (value !== null && typeof value === 'object') {
      for (const [childPath, childValue] of leaves(value as Record<string, unknown>, path)) {
        result.set(childPath, childValue);
      }
    } else {
      result.set(path, value);
    }
  }
  return result;
}

describe('translation files', () => {
  const en = leaves(EN_TRANSLATIONS);
  const es = leaves(ES_TRANSLATIONS);

  // AC-009-04
  it('en.json and es.json have exactly the same keys (all levels)', () => {
    const missingInEs = [...en.keys()].filter((key) => !es.has(key));
    const missingInEn = [...es.keys()].filter((key) => !en.has(key));
    expect(missingInEs).withContext('keys missing in es.json').toEqual([]);
    expect(missingInEn).withContext('keys missing in en.json').toEqual([]);
  });

  // AC-009-04
  it('no value is empty and every value is text', () => {
    for (const [name, map] of [['en', en], ['es', es]] as const) {
      for (const [key, value] of map) {
        expect(typeof value).withContext(`${name}:${key}`).toBe('string');
        expect(String(value).trim()).withContext(`${name}:${key}`).not.toBe('');
      }
    }
  });

  it('uses the same {{params}} in both languages', () => {
    const params = (text: unknown) => (String(text).match(/{{\s*\w+\s*}}/g) ?? []).map((p) => p.replace(/\s/g, '')).sort();
    for (const [key, value] of en) {
      expect(params(es.get(key))).withContext(key).toEqual(params(value));
    }
  });
});
