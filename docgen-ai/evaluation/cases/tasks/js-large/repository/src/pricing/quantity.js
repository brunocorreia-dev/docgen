import { cents } from './rounding.js';

const STEPS = [
  { from: 10, percent: 10 },
  { from: 5, percent: 5 },
];

/** What a customer saves with many units of the same product. */
export function quantityDiscount(price, quantity) {
  const step = STEPS.find(({ from }) => quantity >= from);
  return step ? cents((price * step.percent) / 100) : 0;
}
