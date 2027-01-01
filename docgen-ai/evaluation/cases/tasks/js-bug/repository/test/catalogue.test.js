import assert from 'node:assert/strict';
import { test } from 'node:test';

import { Catalogue } from '../src/catalogue.js';

function shelf() {
  const catalogue = new Catalogue();
  catalogue.add('Persuasion', 'Jane Austen');
  catalogue.add('Emma', 'Jane Austen');
  catalogue.add('Jane Eyre', 'Charlotte Brontë');
  catalogue.add('Dracula', 'Bram Stoker');
  return catalogue;
}

test('finds the text in the title and in the author', () => {
  assert.equal(shelf().search('jane').items.length, 3);
});

test('the books come in order of title', () => {
  const titles = shelf().search('austen').items.map(({ title }) => title);
  assert.deepEqual(titles, ['Emma', 'Persuasion']);
});
