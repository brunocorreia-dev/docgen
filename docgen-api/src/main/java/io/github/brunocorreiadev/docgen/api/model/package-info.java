/**
 * The wire model of {@code docs/api/openapi.yaml}: one record per schema, shared by the REST
 * controllers and by the CLI's {@code --output json}.
 *
 * <p>Both fronts print the same document for the same resource, so a script can move from the CLI
 * to the local API without remapping (D-30, D-33). The records exist because the Core's records are
 * not wire formats: Jackson would print a {@link java.nio.file.Path} as a {@code file:///} URI and
 * an enum with whatever Java name the Core chose. Here every value is a string, number or boolean
 * chosen on purpose: ids as UUID strings, paths as plain absolute paths, instants in ISO 8601 UTC.
 * Request bodies ({@code ProjectCreate}, {@code ProjectUpdate}) carry the contract's limits as Bean
 * Validation constraints.
 *
 * <p>Changing a field here changes the contract: update the matching schema and {@code
 * docs/api/CHANGELOG.md} in the same commit.
 */
package io.github.brunocorreiadev.docgen.api.model;
