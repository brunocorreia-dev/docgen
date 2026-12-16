package io.github.brunocorreiadev.docgen.backend.documents;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;

/** Documents DocGen generates, and where each goes in the repository by default. */
public enum DocumentKind {
  README("README.md", EngineContract.DocumentKind.README),
  ARCHITECTURE("ARCHITECTURE.md", EngineContract.DocumentKind.ARCHITECTURE),
  /** Rendered from the project's requirements, without a model (EP-13). */
  REQUIREMENTS("REQUIREMENTS.md", null);

  private final String fileName;
  private final EngineContract.DocumentKind contract;

  DocumentKind(String fileName, EngineContract.DocumentKind contract) {
    this.fileName = fileName;
    this.contract = contract;
  }

  public String fileName() {
    return fileName;
  }

  /** True when the model writes this document; false when DocGen renders it from its data. */
  public boolean generatedByModel() {
    return contract != null;
  }

  EngineContract.DocumentKind contract() {
    return contract;
  }
}
