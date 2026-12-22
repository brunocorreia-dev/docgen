package io.github.brunocorreiadev.docgen.backend.knowledge;

/** The build systems whose manifests DocGen reads to find a project's modules (D-46). */
public enum Ecosystem {
  /** {@code pom.xml}. */
  MAVEN,
  /** {@code build.gradle} and {@code settings.gradle}, Groovy or Kotlin. */
  GRADLE,
  /** {@code package.json}. */
  NPM,
  /** {@code pyproject.toml}, {@code requirements*.txt} or {@code setup.py}. */
  PYTHON
}
