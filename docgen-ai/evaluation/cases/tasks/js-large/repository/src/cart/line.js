import { Invalid } from '../shared/errors.js';
import { quantityDiscount } from '../pricing/quantity.js';

export function line(product, quantity = 1) {
  if (!Number.isInteger(quantity) || quantity < 1) {
    throw new Invalid('a quantity is a whole number from 1');
  }
  return { product, quantity };
}

/** The price of a line, with the discount for the quantity. */
export function linePrice({ product, quantity }) {
  const price = product.price * quantity;
  return price - quantityDiscount(price, quantity);
}
