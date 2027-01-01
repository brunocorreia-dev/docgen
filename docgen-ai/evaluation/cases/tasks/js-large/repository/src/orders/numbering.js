/** The number of an order: the year, and the place of the order in it. */
export function orderNumber(date, last) {
  return `${date.getUTCFullYear()}/${String(last + 1).padStart(4, '0')}`;
}
