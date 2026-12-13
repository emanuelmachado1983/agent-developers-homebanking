import { ENTRY_TYPE_KEYS, UNKNOWN_ENTRY_TYPE_KEY, entryTypeKey } from './account-labels';

describe('entryTypeKey', () => {
  it('maps every backend entry type to its key', () => {
    for (const [type, key] of Object.entries(ENTRY_TYPE_KEYS)) {
      expect(entryTypeKey(type)).toBe(key);
      expect(key).toBe(`accounts.entryType.${type}`);
    }
  });

  it('never leaks an unknown raw value', () => {
    expect(entryTypeKey('SOMETHING_NEW')).toBe(UNKNOWN_ENTRY_TYPE_KEY);
  });
});
