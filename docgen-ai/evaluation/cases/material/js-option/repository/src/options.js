/** Reads what was written after the name of the program. */
export function options(args) {
  const found = { width: 800, quiet: false };
  for (let i = 0; i < args.length; i++) {
    switch (args[i]) {
      case '--width':
        found.width = Number(args[++i]);
        break;
      case '--quiet':
        found.quiet = true;
        break;
      default:
        throw new Error(`there is no option ${args[i]}`);
    }
  }
  return found;
}
