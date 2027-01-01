const TAX = { books: 0, other: 23 };

/** The part of a price that is tax. The prices of the shop already have it. */
export function taxIn(price, category) {
  const percent = TAX[category] ?? TAX.other;
  return price - Math.round(price / (1 + percent / 100));
}
