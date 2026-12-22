package io.github.brunocorreiadev.docgen.backend.knowledge;

import java.util.List;

/**
 * What one manifest file declares, before the modules are put together by {@link ModuleMapper}.
 *
 * @param name null when the manifest declares none
 * @param children paths or globs, relative to the manifest's directory, of the modules it declares
 * @param parentPath the manifest this one names as its parent, relative to its directory, or null
 * @param commands commands the manifest installs
 */
record Manifest(
    String name,
    String version,
    List<Declared> dependencies,
    List<String> children,
    String parentPath,
    List<String> commands,
    boolean partial) {

  /** A dependency as written. */
  record Declared(String name, String version, String scope) {}

  static Manifest empty(boolean partial) {
    return new Manifest(null, null, List.of(), List.of(), null, List.of(), partial);
  }
}
