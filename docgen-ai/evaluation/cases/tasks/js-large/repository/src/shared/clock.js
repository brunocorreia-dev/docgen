const DAY = 86_400_000;

export function addDays(date, days) {
  return new Date(date.getTime() + days * DAY);
}

/** Whole days from one date to the other. */
export function daysBetween(start, end) {
  return Math.floor((end.getTime() - start.getTime()) / DAY);
}
