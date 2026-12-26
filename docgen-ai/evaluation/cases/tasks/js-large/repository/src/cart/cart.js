import { sum } from '../shared/lists.js';
import { line, linePrice } from './line.js';

export class Cart {
  #lines = [];

  add(product, quantity = 1) {
    const there = this.#lines.find((one) => one.product.id === product.id);
    if (there) {
      there.quantity += quantity;
    } else {
      this.#lines.push(line(product, quantity));
    }
    return this;
  }

  remove(id) {
    this.#lines = this.#lines.filter(({ product }) => product.id !== id);
  }

  lines() {
    return this.#lines.map((one) => ({ ...one }));
  }
}

/** The price of everything in the cart, in cents. */
export function subtotal(cart) {
  return sum(cart.lines(), linePrice);
}
