import assert from 'node:assert/strict';
import { test } from 'node:test';

import { Post } from '../src/post.js';

test('the address has no accents and no punctuation', () => {
  assert.equal(new Post('São João: a festa!', '').address(), '/posts/sao-joao-a-festa');
});

test('the summary ends at a word', () => {
  assert.equal(new Post('Short', 'one two three').summary(9), 'one two…');
});
