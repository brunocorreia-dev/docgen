import { sum } from '../shared/lists.js';

const BOX = 100;

/** The weight of what is in a cart with its box, in grams. */
export function weightOf(cart) {
  return BOX + sum(cart.lines(), ({ product, quantity }) => product.weight * quantity);
}
