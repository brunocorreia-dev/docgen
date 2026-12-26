import { Cart } from './cart.js';

/** The cart of a visitor who signs in: what was there before, and then what is new. */
export function merged(saved, visitor) {
  const cart = new Cart();
  for (const { product, quantity } of [...saved.lines(), ...visitor.lines()]) {
    cart.add(product, quantity);
  }
  return cart;
}
