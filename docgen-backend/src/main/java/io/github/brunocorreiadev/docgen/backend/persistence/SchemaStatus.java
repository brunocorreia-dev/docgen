package io.github.brunocorreiadev.docgen.backend.persistence;

/**
 * Which migrations the open database has.
 *
 * @param version the last migration applied, such as {@code 9}; null in a database without any
 * @param pending migrations this DocGen brings and the database does not have yet
 * @param newer whether this DocGen does not know the last one: a newer release wrote the database
 */
public record SchemaStatus(String version, int pending, boolean newer) {}
