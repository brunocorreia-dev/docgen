/** Whether a card number has no mistake, by its last digit (Luhn). */
export function isCardNumber(number) {
  const digits = [...number.replace(/\s/g, '')].reverse().map(Number);
  if (digits.length < 12 || digits.some(Number.isNaN)) {
    return false;
  }
  const doubled = digits.map((digit, index) => (index % 2 ? digit * 2 : digit));
  return doubled.reduce((all, digit) => all + (digit > 9 ? digit - 9 : digit), 0) % 10 === 0;
}

export function masked(number) {
  return `•••• ${number.replace(/\s/g, '').slice(-4)}`;
}
