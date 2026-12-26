// Hidden checks: one function for each, which returns what it observed.

import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

const load = (path) => import(pathToFileURL(path).href);

export async function address_of_a_post() {
  const { Post } = await load('src/post.js');
  return new Post('Olá, mundo! (2)', '').address();
}

export async function signature_of_an_author() {
  const { Author } = await load('src/author.js');
  return new Author('  martin luther  king ').signature();
}

export async function entry_of_the_feed() {
  const { feed } = await load('src/feed.js');
  const { Author } = await load('src/author.js');
  const { Post } = await load('src/post.js');
  return feed([new Post('On engines', 'Text', new Author('Ada Lovelace'))]);
}

export async function what_the_new_file_has() {
  return Object.keys(await load('src/text.js')).sort();
}

export const the_old_file = () => existsSync('src/legacy.js');

export const who_imports_the_old_file = () =>
  readdirSync('src').filter((name) => readFileSync(`src/${name}`, 'utf8').includes('legacy.js'));
