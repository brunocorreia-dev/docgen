import { longDate } from './dates.js';
import { money } from './money.js';
import { filled, TEMPLATES } from './templates.js';

/** What a customer receives after a purchase. */
export function orderEmail(order) {
  const { customer, number, placedAt, price } = order;
  const values = { name: customer.name, number, date: longDate(placedAt), due: money(price.due) };
  return { to: customer.email, subject: `Order ${number}`, text: filled(TEMPLATES.placed, values) };
}
