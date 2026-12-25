/** The products that are about to end, with the ones that have less first. */
export function toOrder(catalog, stock, lowest = 5) {
  return catalog
    .all()
    .map(({ id, name }) => ({ id, name, units: stock.available(id) }))
    .filter(({ units }) => units < lowest)
    .sort((a, b) => a.units - b.units);
}
