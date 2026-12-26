import { Invalid } from '../shared/errors.js';
import { cents } from './rounding.js';

/** A coupon takes a percentage or an amount in cents, up to a day. */
export function coupon(code, { percent = 0, amount = 0, until = null }) {
  if (percent < 0 || percent > 100 || amount < 0) {
    throw new Invalid(`${code} is not a valid coupon`);
  }
  return Object.freeze({ code, percent, amount, until });
}

export function isValid(coupon, today) {
  return coupon.until === null || today <= coupon.until;
}

/** What the coupon takes from a price. It is never more than the price. */
export function discountOf(coupon, price) {
  return Math.min(cents((price * coupon.percent) / 100) + coupon.amount, price);
}
