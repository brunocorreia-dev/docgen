import assert from 'node:assert/strict';
import { test } from 'node:test';

import { options } from '../src/options.js';

test('the width is a number', () => {
  assert.equal(options(['--width', '320']).width, 320);
});

test('what is not an option is an error', () => {
  assert.throws(() => options(['--height']), /there is no option/);
});
