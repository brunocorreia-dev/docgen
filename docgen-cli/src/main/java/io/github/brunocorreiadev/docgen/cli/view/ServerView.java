package io.github.brunocorreiadev.docgen.cli.view;

/**
 * What {@code docgen serve --output json} prints once the server is ready: one document on one
 * line, so a script can read the address while the server runs. The token is never part of it;
 * clients read it from the discovery file, which only the user can open.
 *
 * @param url base URL of the server, such as {@code http://127.0.0.1:7311}
 * @param port TCP port, also when the system chose it ({@code --port 0})
 * @param pid process that runs the server
 * @param dataDirectory the data directory the server holds
 * @param version the application's version
 * @param apiContract version of {@code docs/api/openapi.yaml} the server implements
 */
public record ServerView(
    String url, int port, long pid, String dataDirectory, String version, String apiContract) {}
