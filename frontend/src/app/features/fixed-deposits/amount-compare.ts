/**
 * True when the decimal string `a` is greater than `b` (both like `1500.50`, as the API sends them). Compares the
 * text digit by digit: amounts are never converted to numbers or added up in the frontend.
 */
export function isAmountGreater(a: string, b: string): boolean {
  const [aInt, aDec = ''] = splitAmount(a);
  const [bInt, bDec = ''] = splitAmount(b);
  if (aInt.length !== bInt.length) {
    return aInt.length > bInt.length;
  }
  if (aInt !== bInt) {
    return aInt > bInt;
  }
  const width = Math.max(aDec.length, bDec.length);
  return aDec.padEnd(width, '0') > bDec.padEnd(width, '0');
}

function splitAmount(value: string): [string, string] {
  const [integer, decimals = ''] = value.trim().split('.');
  return [integer.replace(/^0+(?=\d)/, ''), decimals];
}
