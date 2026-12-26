/**
 * One page of a list. Pages start at 1, and a number out of range gives the nearest page.
 * A list without items has one page, which is empty.
 */
export function page(items, number, size = 10) {
  const pages = Math.max(Math.ceil(items.length / size), 1);
  const current = Math.min(Math.max(number, 1), pages);
  const start = (current - 1) * size;
  return { items: items.slice(start, start + size), number: current, pages };
}
