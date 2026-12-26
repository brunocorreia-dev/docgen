import { Invalid } from '../shared/errors.js';

/** A product. The price is in cents and the weight in grams. */
export function product(id, name, price, { category = 'other', weight = 500 } = {}) {
  if (!Number.isInteger(price) || price < 0) {
    throw new Invalid(`${name} has no valid price`);
  }
  return Object.freeze({ id, name, price, category, weight });
}
