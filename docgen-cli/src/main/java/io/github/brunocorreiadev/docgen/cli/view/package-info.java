/**
 * JSON documents printed by {@code --output json}.
 *
 * <p>Each record mirrors one schema of {@code docs/api/openapi.yaml} field by field, so a script
 * can move from the CLI to the local API (B4) without remapping. They exist because the Core's
 * records are not wire formats: Jackson would print a {@link java.nio.file.Path} as a {@code
 * file:///} URI and an enum with its Java name wherever the Core chose one. Here every value is a
 * string, number or boolean chosen on purpose: ids as UUID strings, paths as plain absolute paths,
 * instants in ISO 8601 UTC.
 *
 * <p>Changing a field here changes the CLI contract: update the matching schema and {@code
 * docs/api/CHANGELOG.md} in the same commit.
 */
package io.github.brunocorreiadev.docgen.cli.view;
