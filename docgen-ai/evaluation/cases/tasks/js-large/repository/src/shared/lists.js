export function sum(items, value) {
  return items.reduce((total, item) => total + value(item), 0);
}

export function groupBy(items, key) {
  const groups = new Map();
  for (const item of items) {
    const name = key(item);
    groups.set(name, [...(groups.get(name) ?? []), item]);
  }
  return groups;
}

export function sortedBy(items, value) {
  return [...items].sort((a, b) => value(a) - value(b));
}
