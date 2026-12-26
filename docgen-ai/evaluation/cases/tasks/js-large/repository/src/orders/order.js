import { problems } from '../cart/limits.js';
import { isValid } from '../pricing/coupon.js';
import { total } from '../pricing/total.js';
import { Invalid } from '../shared/errors.js';
import { orderNumber } from './numbering.js';

/** Turns a cart into an order. A coupon that is no longer valid is left out. */
export function placeOrder(cart, customer, address, { coupon = null, giftCard = null, now, last = 0 }) {
  const found = problems(cart);
  if (found.length) {
    throw new Invalid(found.join('; '));
  }
  const used = coupon && isValid(coupon, now) ? coupon : null;
  const price = total(cart, address, { coupon: used, giftCard });
  giftCard?.pay(price.card);
  return {
    number: orderNumber(now, last),
    customer,
    address,
    lines: cart.lines(),
    coupon: used?.code ?? null,
    price,
    status: 'placed',
    placedAt: now,
  };
}
