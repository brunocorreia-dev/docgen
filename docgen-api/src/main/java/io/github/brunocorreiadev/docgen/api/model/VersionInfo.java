package io.github.brunocorreiadev.docgen.api.model;

/**
 * The {@code VersionInfo} schema.
 *
 * @param application version of the DocGen build, such as {@code 0.1.0}
 * @param apiContract version of {@code docs/api/openapi.yaml} this server implements
 * @param engineContract MAJOR version of the engine contract this build speaks; whether the engine
 *     is running is in the system status, so this answer never waits for the engine
 */
public record VersionInfo(String application, String apiContract, String engineContract) {}
