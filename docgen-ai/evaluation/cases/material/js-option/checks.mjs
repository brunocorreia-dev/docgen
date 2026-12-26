// Hidden checks: one function for each, which returns what it observed.

import { pathToFileURL } from 'node:url';

const { options } = await import(pathToFileURL('src/options.js').href);

export const the_new_name = () => options(['--silent']);
export const the_old_name = () => options(['--quiet']);
export const without_options = () => options([]);
