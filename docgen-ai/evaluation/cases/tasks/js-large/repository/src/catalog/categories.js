import { capitalised } from '../shared/text.js';

export const CATEGORIES = ['books', 'games', 'kitchen', 'garden', 'other'];

export function inCategory(catalog, category) {
  return catalog.all().filter((product) => product.category === category);
}

/** The menu of the shop: only the categories that have a product. */
export function menu(catalog) {
  return CATEGORIES.filter((category) => inCategory(catalog, category).length).map(capitalised);
}
