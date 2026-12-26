import { linePrice } from '../cart/line.js';
import { money } from '../messages/money.js';

/** The lines of a receipt. What is zero does not appear, except what is left to pay. */
export function receipt({ lines, price }) {
  const rows = lines.map((one) => [`${one.quantity} × ${one.product.name}`, linePrice(one)]);
  rows.push(['Shipping', price.shipping], ['Coupon', -price.discount], ['Gift card', -price.card]);
  const shown = rows.filter(([, value]) => value !== 0);
  return [...shown, ['To pay', price.due]].map(([name, value]) => `${name}: ${money(value)}`);
}
