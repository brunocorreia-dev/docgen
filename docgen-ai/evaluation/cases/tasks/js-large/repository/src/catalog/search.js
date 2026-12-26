import { plain } from '../shared/text.js';

/** The products that have every word of the text in the name. */
export function search(catalog, text) {
  const words = plain(text).split(/\s+/).filter(Boolean);
  return catalog.all().filter(({ name }) => words.every((word) => plain(name).includes(word)));
}
