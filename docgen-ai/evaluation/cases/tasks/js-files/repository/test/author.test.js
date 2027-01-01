import assert from 'node:assert/strict';
import { test } from 'node:test';

import { Author } from '../src/author.js';

test('an author signs with the initials', () => {
  assert.equal(new Author('Grace Hopper').signature(), 'GH');
});
