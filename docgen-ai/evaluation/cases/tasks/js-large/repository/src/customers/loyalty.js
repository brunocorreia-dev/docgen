import { sum } from '../shared/lists.js';

const CENTS_FOR_A_POINT = 100;

/** The points of a customer: one for each euro of products in the orders that were not cancelled. */
export function points(orders) {
  const counted = orders.filter(({ status }) => status !== 'cancelled');
  return sum(counted, ({ price }) => Math.floor(price.products / CENTS_FOR_A_POINT));
}
