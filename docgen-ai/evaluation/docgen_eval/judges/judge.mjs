// Runs inside the zone of the judge, next to the evaluated code: it reports and decides nothing.
//
//   judge.mjs tests <folder>        one line for each test: {"test": id, "passed": …}
//   judge.mjs check <file> <name>   what one hidden check observed: {"value": …} or {"raised": …}
//
// The answers go to descriptor 3, so nothing that the evaluated code prints is taken for one.

import { readdirSync, writeSync } from 'node:fs';
import { join, relative } from 'node:path';
import { run } from 'node:test';
import { pathToFileURL } from 'node:url';

const answer = (value) => writeSync(3, JSON.stringify(value) + '\n');

async function tests(folder) {
  const files = readdirSync(folder, { recursive: true })
    .filter((name) => /\.test\.m?js$/.test(name))
    .sort()
    .map((name) => join(process.cwd(), folder, name));
  const above = [];
  const seen = (passed) => (test) => {
    if (test.details?.type === 'suite') return;
    const names = [...above.slice(0, test.nesting), test.name];
    const file = relative(process.cwd(), test.file ?? '');
    answer({ test: `${file}: ${names.join(' > ')}`, passed: passed && !test.skip && !test.todo });
  };
  // A file that cannot be loaded is reported as one failed test, with the name of the file.
  await new Promise((resolve, reject) => {
    run({ files, concurrency: false })
      .on('test:start', (test) => {
        above[test.nesting] = test.name;
      })
      .on('test:pass', seen(true))
      .on('test:fail', seen(false))
      .on('end', resolve)
      .on('error', reject)
      .resume();
  });
}

async function check(file, name) {
  let value;
  try {
    const checks = await import(pathToFileURL(file).href);
    value = await checks[name]();
  } catch (error) {
    answer({ raised: error?.constructor?.name ?? typeof error });
    return;
  }
  answer({ value: value === undefined ? null : value });
}

const [what, ...given] = process.argv.slice(2);
await { tests, check }[what](...given);
process.exit(0); // a timer that the code left behind does not hold the answer
