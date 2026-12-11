package io.github.brunocorreiadev.docgen.backend.ai;

/** Queue an AI operation waits in. Each lane runs one operation at a time (D-24). */
public enum Lane {
  /** Anything that runs a model: analysis, documents, chat, inference test. */
  INFERENCE,
  /** Model downloads, which do not compete for the model but for the network and disk. */
  DOWNLOAD
}
