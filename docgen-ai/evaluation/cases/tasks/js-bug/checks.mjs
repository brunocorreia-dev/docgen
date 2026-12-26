// Hidden checks: one function for each, which returns what it observed.

import { pathToFileURL } from 'node:url';

const load = (path) => import(pathToFileURL(path).href);
const { page } = await load('src/pages.js');
const { Catalogue } = await load('src/catalogue.js');

const list = (length) => Array.from({ length }, (_, index) => index + 1);

export const full_last_page = () => page(list(20), 2);
export const one_full_page = () => page(list(10), 1).pages;
export const one_item_more = () => page(list(11), 2);
export const no_items = () => page([], 1);
export const another_size = () => page(list(6), 2, 3);
export const a_page_after_the_last = () => page(list(20), 3).number;

export function a_search_that_finds_nothing() {
  const catalogue = new Catalogue();
  catalogue.add('Emma', 'Jane Austen');
  return catalogue.search('Dracula');
}
