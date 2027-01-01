import { linePrice } from '../cart/line.js';
import { cents } from '../pricing/rounding.js';
import { sum } from '../shared/lists.js';

/**
 * What a customer gets back for some lines of an order. The coupon of the order goes with them, in
 * proportion to their price. The shipping does not come back.
 */
export function refundOf(order, lines) {
  const { products, discount } = order.price;
  const returned = sum(lines, linePrice);
  return products ? returned - cents((discount * returned) / products) : 0;
}
