package io.github.brunocorreiadev.docgen.backend.knowledge;

import java.util.List;

/**
 * What a repository is made of, found without a model and without running anything from it (D-46):
 * its modules and how they depend on each other, its technologies, where it starts and where it is
 * documented.
 *
 * <p>Names, versions and titles are copied from the repository's files. They are untrusted text:
 * data to show or to send to a model as data, never instructions.
 *
 * @param modules sorted by manifest path
 * @param languages most files first
 * @param technologies sorted by name
 * @param entryPoints sorted by path
 * @param documentation sorted by kind, then path
 * @param files files DocGen may read in the repository
 * @param bytes their size on disk
 * @param truncated whether a limit left something out
 */
public record ProjectMap(
    List<Module> modules,
    List<Language> languages,
    List<Technology> technologies,
    List<EntryPoint> entryPoints,
    List<Document> documentation,
    int files,
    long bytes,
    boolean truncated) {

  public ProjectMap {
    modules = List.copyOf(modules);
    languages = List.copyOf(languages);
    technologies = List.copyOf(technologies);
    entryPoints = List.copyOf(entryPoints);
    documentation = List.copyOf(documentation);
  }

  /**
   * One build manifest and the directory it describes.
   *
   * @param manifest path of the manifest, which identifies the module
   * @param directory the module's directory, {@code "."} for the repository's root
   * @param name as the build system names it ({@code group:artifact} for Maven, {@code :core} for a
   *     Gradle subproject), or the directory's name when the manifest declares none
   * @param version as declared, or null
   * @param parent manifest of the module that declares this one as its own, or null. Being in a
   *     subdirectory is not enough
   * @param files readable files under the directory that belong to no deeper module
   * @param partial whether the manifest has parts only its build system could resolve
   * @param error why the manifest could not be read, or null
   */
  public record Module(
      String manifest,
      String directory,
      Ecosystem ecosystem,
      String name,
      String version,
      String parent,
      int files,
      List<Dependency> dependencies,
      boolean partial,
      String error) {

    public Module {
      dependencies = List.copyOf(dependencies);
    }
  }

  /**
   * A dependency as the manifest declares it.
   *
   * @param version as declared (a range, a property), or null when the manifest has none
   * @param scope the build system's own word: {@code compile}, {@code test}, {@code dev}...
   * @param module manifest of the project's own module this names, or null for an external one
   */
  public record Dependency(String name, String version, String scope, String module) {}

  /** A programming or markup language, told by file name. */
  public record Language(String name, int files, long bytes) {}

  /** A technology and the files that show it is used. */
  public record Technology(String name, List<String> evidence) {
    public Technology {
      evidence = List.copyOf(evidence);
    }
  }

  /** Where execution starts. */
  public enum EntryPointKind {
    /** A source file with a main function. */
    MAIN,
    /** A command a manifest installs ({@code bin} in npm, {@code scripts} in Python). */
    COMMAND,
    /** A container image. */
    CONTAINER,
    /** The page of a web application. */
    WEB_PAGE
  }

  /**
   * @param name the class, command or file
   * @param module manifest of the module it belongs to, or null
   */
  public record EntryPoint(EntryPointKind kind, String name, String path, String module) {}

  /** What a documentation file is for, told by its name and place. */
  public enum DocumentKind {
    README,
    ARCHITECTURE,
    /** An architecture decision record. */
    DECISION,
    API_CONTRACT,
    CHANGELOG,
    CONTRIBUTING,
    SECURITY,
    LICENSE,
    GUIDE
  }

  /**
   * @param title the file's first heading, or null
   */
  public record Document(DocumentKind kind, String path, String title) {}
}
