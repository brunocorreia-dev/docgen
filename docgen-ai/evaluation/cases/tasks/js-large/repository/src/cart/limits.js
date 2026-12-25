const MOST_UNITS = 20;
const MOST_LINES = 50;

/** What stops a cart from becoming an order. */
export function problems(cart) {
  const lines = cart.lines();
  const found = lines
    .filter(({ quantity }) => quantity > MOST_UNITS)
    .map(({ product }) => `no more than ${MOST_UNITS} units of ${product.name}`);
  if (lines.length === 0) {
    found.push('the cart is empty');
  }
  if (lines.length > MOST_LINES) {
    found.push(`no more than ${MOST_LINES} products`);
  }
  return found;
}
