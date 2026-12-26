/** An identifier such as "C-00042". */
export function identifier(prefix, number) {
  return `${prefix}-${String(number).padStart(5, '0')}`;
}
