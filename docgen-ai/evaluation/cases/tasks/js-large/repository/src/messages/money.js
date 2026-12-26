/** Cents as they are read: "€12.50", or "-€0.99". */
export function money(value) {
  const text = (Math.abs(value) / 100).toFixed(2);
  return `${value < 0 ? '-' : ''}€${text}`;
}
