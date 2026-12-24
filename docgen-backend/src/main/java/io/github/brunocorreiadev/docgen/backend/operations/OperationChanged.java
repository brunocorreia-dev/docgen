package io.github.brunocorreiadev.docgen.backend.operations;

/**
 * An operation was created or changed state. Published inside the transaction that did it, so what
 * a listener writes is kept, or lost, with the change.
 */
public record OperationChanged(OperationInfo operation) {}
