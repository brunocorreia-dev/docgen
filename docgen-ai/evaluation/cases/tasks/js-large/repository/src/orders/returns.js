import { daysBetween } from '../shared/clock.js';

const DAYS = 30;

/** Whether an order can come back: 30 days, from the day it got there. */
export function canReturn(order, deliveredAt, today) {
  return order.status === 'delivered' && daysBetween(deliveredAt, today) <= DAYS;
}
