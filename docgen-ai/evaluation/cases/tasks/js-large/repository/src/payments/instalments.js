/** A price in equal parts. The cents that are left go to the first ones. */
export function instalments(price, parts) {
  const each = Math.floor(price / parts);
  const left = price - each * parts;
  return Array.from({ length: parts }, (_, index) => each + (index < left ? 1 : 0));
}
