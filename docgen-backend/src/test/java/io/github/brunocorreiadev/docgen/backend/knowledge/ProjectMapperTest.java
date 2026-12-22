package io.github.brunocorreiadev.docgen.backend.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Dependency;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Document;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.DocumentKind;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.EntryPoint;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.EntryPointKind;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Language;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Module;
import io.github.brunocorreiadev.docgen.backend.knowledge.ProjectMap.Technology;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The project map of small repositories held in memory (B6-T1, B6-T2). */
class ProjectMapperTest {

  private final Map<String, String> files = new TreeMap<>();

  private ProjectMap map() {
    List<InventoryEntry> entries =
        files.entrySet().stream()
            .map(e -> new InventoryEntry(e.getKey(), e.getValue().length(), 0))
            .toList();
    return ProjectMapper.map(new Inventory(entries, List.of(), false), files::get);
  }

  private static Module module(ProjectMap map, String manifest) {
    return map.modules().stream()
        .filter(m -> m.manifest().equals(manifest))
        .findFirst()
        .orElseThrow(() -> new AssertionError(manifest + " not in " + map.modules()));
  }

  private static String pom(String artifact, String body) {
    return "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"><artifactId>"
        + artifact
        + "</artifactId>"
        + body
        + "</project>";
  }

  // ---------- Maven ----------

  @Test
  void mapsAMavenBuildWithItsInternalDependencies() {
    files.put(
        "pom.xml",
        pom(
            "shop",
            "<groupId>org.example</groupId><version>1.0</version>"
                + "<parent><groupId>org.springframework.boot</groupId>"
                + "<artifactId>spring-boot-starter-parent</artifactId><version>4.2.1</version>"
                + "<relativePath/></parent>"
                + "<modules><module>core</module><module>./apps/cli</module></modules>"));
    String parent =
        "<parent><groupId>org.example</groupId><artifactId>shop</artifactId>"
            + "<version>1.0</version></parent>";
    files.put("core/pom.xml", pom("core", parent));
    files.put("core/src/main/java/Core.java", "class Core {}");
    files.put(
        "apps/cli/pom.xml",
        pom(
            "cli",
            parent
                + "<dependencies>"
                + "<dependency><groupId>${project.groupId}</groupId><artifactId>core</artifactId>"
                + "<version>${project.version}</version></dependency>"
                + "<dependency><groupId>org.junit.jupiter</groupId>"
                + "<artifactId>junit-jupiter</artifactId><scope>test</scope></dependency>"
                + "</dependencies>"));

    ProjectMap map = map();

    assertThat(map.modules())
        .extracting(Module::manifest, Module::directory, Module::name, Module::version)
        .containsExactly(
            tuple("apps/cli/pom.xml", "apps/cli", "org.example:cli", "1.0"),
            tuple("core/pom.xml", "core", "org.example:core", "1.0"),
            tuple("pom.xml", ".", "org.example:shop", "1.0"));
    assertThat(module(map, "core/pom.xml").parent()).isEqualTo("pom.xml");
    assertThat(module(map, "apps/cli/pom.xml").parent()).isEqualTo("pom.xml");
    assertThat(module(map, "pom.xml").parent()).isNull();
    assertThat(module(map, "core/pom.xml").files()).isEqualTo(2);
    assertThat(module(map, "apps/cli/pom.xml").dependencies())
        .containsExactly(
            new Dependency("org.example:core", "${project.version}", "compile", "core/pom.xml"),
            new Dependency("org.junit.jupiter:junit-jupiter", null, "test", null));
    // The external parent says what the build is made of, so it is kept as a dependency.
    assertThat(module(map, "pom.xml").dependencies())
        .containsExactly(
            new Dependency(
                "org.springframework.boot:spring-boot-starter-parent", "4.2.1", "parent", null));
    assertThat(map.technologies())
        .extracting(Technology::name)
        .containsExactly("JUnit 5", "Maven", "Spring Boot");
  }

  @Test
  void aMavenParentCountsOnlyWhenThePathLeadsToTheArtifactItNames() {
    files.put("pom.xml", pom("tools", "<groupId>org.other</groupId>"));
    files.put(
        "app/pom.xml",
        pom("app", "<parent><groupId>org.company</groupId><artifactId>base</artifactId></parent>"));

    assertThat(module(map(), "app/pom.xml").parent()).isNull();
  }

  @Test
  void anExternalEntityOrADoctypeIsRefusedAndTheMapGoesOn() {
    files.put(
        "pom.xml",
        "<!DOCTYPE project [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>"
            + "<project><artifactId>&x;</artifactId></project>");
    files.put("other/pom.xml", pom("other", ""));
    files.put("broken/pom.xml", "<project><artifactId>");

    ProjectMap map = map();

    assertThat(module(map, "pom.xml"))
        .returns("pom.xml", Module::name)
        .returns(true, Module::partial)
        .extracting(Module::error)
        .asString()
        .startsWith("not valid XML");
    assertThat(module(map, "broken/pom.xml").error()).startsWith("not valid XML");
    assertThat(module(map, "other/pom.xml").error()).isNull();
  }

  // ---------- npm ----------

  @Test
  void mapsNpmWorkspaces() {
    files.put(
        "package.json",
        "{\"name\":\"root\",\"workspaces\":[\"packages/*\",\"!packages/old\"],"
            + "\"devDependencies\":{\"vite\":\"^7.0.0\"}}");
    files.put(
        "packages/ui/package.json",
        "{\"name\":\"@shop/ui\",\"version\":\"0.2.0\",\"bin\":\"cli.js\","
            + "\"dependencies\":{\"@shop/core\":\"workspace:*\",\"react\":\"19.0.0\"}}");
    files.put("packages/core/package.json", "{\"name\":\"@shop/core\"}");
    files.put("packages/old/package.json", "{}");
    files.put("examples/demo/package.json", "{\"name\":\"demo\"}");
    files.put("packages/ui/index.html", "<html></html>");

    ProjectMap map = map();

    assertThat(module(map, "packages/ui/package.json").parent()).isEqualTo("package.json");
    assertThat(module(map, "packages/core/package.json").parent()).isEqualTo("package.json");
    assertThat(module(map, "packages/old/package.json"))
        .returns(null, Module::parent)
        .returns("old", Module::name);
    // In a subdirectory, but nobody declares it.
    assertThat(module(map, "examples/demo/package.json").parent()).isNull();
    assertThat(module(map, "packages/ui/package.json").dependencies())
        .containsExactly(
            new Dependency("@shop/core", "workspace:*", "runtime", "packages/core/package.json"),
            new Dependency("react", "19.0.0", "runtime", null));
    assertThat(map.entryPoints())
        .containsExactly(
            new EntryPoint(
                EntryPointKind.WEB_PAGE,
                "index.html",
                "packages/ui/index.html",
                "packages/ui/package.json"),
            new EntryPoint(
                EntryPointKind.COMMAND,
                "ui",
                "packages/ui/package.json",
                "packages/ui/package.json"));
  }

  @Test
  void aPnpmWorkspaceIsPartialBecauseItsListIsNotRead() {
    files.put("package.json", "{\"name\":\"root\"}");
    files.put("pnpm-workspace.yaml", "packages:\n  - 'packages/*'\n");
    files.put("web/package.json", "[1, 2]");

    ProjectMap map = map();

    assertThat(module(map, "package.json").partial()).isTrue();
    assertThat(module(map, "web/package.json").error()).isEqualTo("not a JSON object");
  }

  // ---------- Python ----------

  @Test
  void mapsPyprojectWithUvWorkspace() {
    files.put(
        "pyproject.toml",
        """
        [project]
        name = "Shop_API"
        version = "1.2.0"
        dependencies = [
            "fastapi>=0.115,<1; python_version > '3.12'",  # web
            "shop.core",
            "uvicorn[standard]==0.34.0",
        ]
        [project.optional-dependencies]
        ml = ["torch"]
        [project.scripts]
        shop = "shop:main"
        [dependency-groups]
        dev = ["pytest>=8", {include-group = "lint"}]
        [tool.uv.workspace]
        members = ["libs/*"]
        """);
    files.put(
        "libs/core/pyproject.toml",
        "[project]\nname = \"shop-core\"\ndynamic = [\"dependencies\"]");
    files.put("shop/__main__.py", "main()");

    ProjectMap map = map();

    assertThat(module(map, "pyproject.toml").dependencies())
        .containsExactly(
            new Dependency("fastapi", ">=0.115,<1", "runtime", null),
            new Dependency("shop.core", null, "runtime", "libs/core/pyproject.toml"),
            new Dependency("uvicorn", "==0.34.0", "runtime", null),
            new Dependency("torch", null, "extra:ml", null),
            new Dependency("pytest", ">=8", "group:dev", null));
    assertThat(module(map, "libs/core/pyproject.toml"))
        .returns("pyproject.toml", Module::parent)
        .returns(true, Module::partial);
    assertThat(map.entryPoints())
        .extracting(EntryPoint::kind, EntryPoint::name)
        .containsExactly(tuple(EntryPointKind.COMMAND, "shop"), tuple(EntryPointKind.MAIN, "shop"));
    assertThat(map.technologies())
        .extracting(Technology::name)
        .containsExactly("FastAPI", "pytest", "Python packaging", "PyTorch", "Uvicorn");
  }

  @Test
  void joinsToolSettingsWithTheRequirementsOfTheSameDirectory() {
    files.put("pyproject.toml", "[tool.ruff]\nline-length = 100\n");
    files.put("requirements.txt", "flask==3.1.0  # web\n# comment\n-r base.txt\n\nNumPy\n");
    files.put("requirements-dev.txt", "pytest\nflask\ngit+https://example.org/x.git\n");
    files.put("tool/setup.py", "from setuptools import setup");
    files.put("requirementsx.txt", "ignored");

    ProjectMap map = map();

    assertThat(map.modules())
        .extracting(Module::manifest)
        .containsExactly("pyproject.toml", "tool/setup.py");
    assertThat(module(map, "pyproject.toml"))
        .returns(true, Module::partial)
        .extracting(Module::dependencies)
        .isEqualTo(
            List.of(
                new Dependency("flask", "==3.1.0", "runtime", null),
                new Dependency("NumPy", null, "runtime", null),
                new Dependency("pytest", null, "dev", null)));
    assertThat(module(map, "tool/setup.py").partial()).isTrue();
  }

  @Test
  void aPoetryProjectIsReadToo() {
    files.put(
        "pyproject.toml",
        """
        [tool.poetry]
        name = "app"
        [tool.poetry.dependencies]
        python = "^3.13"
        django = "^5.1"
        celery = { version = "5.4", extras = ["redis"] }
        """);

    assertThat(module(map(), "pyproject.toml").dependencies())
        .containsExactly(
            new Dependency("django", "^5.1", "runtime", null),
            new Dependency("celery", "5.4", "runtime", null));
  }

  // ---------- Gradle ----------

  @Test
  void mapsTheLiteralDeclarationsOfGradle() {
    files.put(
        "settings.gradle.kts",
        """
        rootProject.name = "shop" // include("ghost")
        include("core",
            ":services:api")
        """);
    files.put("build.gradle.kts", "buildscript { dependencies { classpath(\"a:b:1\") } }\n");
    files.put("core/build.gradle", "version = '2.0'\n");
    files.put(
        "services/api/build.gradle.kts",
        """
        dependencies {
            implementation(project(":core"))
            implementation("org.flywaydb:flyway-core:12.0") { isTransitive = false }
            implementation(platform("org.example:bom:1"))
            testImplementation(libs.junit) // a version catalog: only Gradle knows it
            runtimeOnly("com.h2database:h2")
            implementation("org.example:$name:1")
            /* api("commented:out:1") */
        }
        tasks { register("x:y:z") { } }
        """);

    ProjectMap map = map();

    assertThat(map.modules())
        .extracting(Module::manifest, Module::name, Module::version, Module::parent)
        .containsExactly(
            tuple("build.gradle.kts", "shop", null, null),
            tuple("core/build.gradle", ":core", "2.0", "build.gradle.kts"),
            tuple("services/api/build.gradle.kts", ":services:api", null, "build.gradle.kts"));
    assertThat(module(map, "build.gradle.kts").dependencies()).isEmpty();
    assertThat(module(map, "services/api/build.gradle.kts").dependencies())
        .containsExactly(
            new Dependency(":core", null, "implementation", "core/build.gradle"),
            new Dependency("org.flywaydb:flyway-core", "12.0", "implementation", null),
            new Dependency("org.example:bom", "1", "implementation", null),
            new Dependency("com.h2database:h2", null, "runtimeOnly", null));
    assertThat(map.modules()).allMatch(Module::partial);
  }

  // ---------- Entry points, documentation, languages ----------

  @Test
  void findsMainFunctionsOutsideTestsAndStrings() {
    files.put("src/main/java/App.java", "class App {\n  public static void main(String[] a) {}\n}");
    files.put("src/test/java/AppTest.java", "  public static void main(String[] a) {}");
    files.put("src/main/java/Doc.java", "String s = \"public static void main(\";");
    files.put("tool.py", "if __name__ == \"__main__\":\n    run()\n");
    files.put("cmd/server/main.go", "package main\nfunc main() {}\n");
    files.put("deploy/Dockerfile.prod", "FROM scratch");

    assertThat(map().entryPoints())
        .containsExactly(
            new EntryPoint(EntryPointKind.MAIN, "main", "cmd/server/main.go", null),
            new EntryPoint(
                EntryPointKind.CONTAINER, "Dockerfile.prod", "deploy/Dockerfile.prod", null),
            new EntryPoint(EntryPointKind.MAIN, "App", "src/main/java/App.java", null),
            new EntryPoint(EntryPointKind.MAIN, "tool", "tool.py", null));
  }

  @ParameterizedTest
  @CsvSource({
    "README.md, README",
    "gui/README.pt-BR.md, README",
    "docs/adr/0001-java.md, DECISION",
    "docs/architecture/target.md, ARCHITECTURE",
    "docs/visao-arquitetura.md, ARCHITECTURE",
    "docs/api/openapi.yaml, API_CONTRACT",
    "CHANGELOG.md, CHANGELOG",
    "LICENSE, LICENSE",
    "SECURITY.md, SECURITY",
    "docs/uso.adoc, GUIDE",
    "PLAN.md, GUIDE",
    "src/notes.md, ",
    "src/config.yaml, ",
    "src/App.java, ",
    "docs/data.txt, "
  })
  void tellsWhatAFileDocuments(String path, DocumentKind kind) {
    assertThat(Documentation.kindOf(path)).isEqualTo(kind);
  }

  @Test
  void documentsCarryTheirFirstHeadingAsOneSafeLine() {
    files.put("README.md", "intro\n#\n# Shop \u202e\u0007store\n# Other");
    files.put("docs/uso.adoc", "= Como usar\n");
    files.put("docs/api.rst", "Title\n=====\n");

    assertThat(map().documentation())
        .containsExactly(
            new Document(DocumentKind.README, "README.md", "Shop   store"),
            new Document(DocumentKind.GUIDE, "docs/api.rst", null),
            new Document(DocumentKind.GUIDE, "docs/uso.adoc", "Como usar"));
  }

  @Test
  void countsLanguagesByFiles() {
    files.put("a/A.java", "1234");
    files.put("b/B.java", "12");
    files.put("Dockerfile", "1");
    files.put(".editorconfig", "1");
    files.put("x.unknown", "1");

    ProjectMap map = map();

    assertThat(map.languages())
        .containsExactly(new Language("Java", 2, 6), new Language("Dockerfile", 1, 1));
    assertThat(map.files()).isEqualTo(5);
    assertThat(map.bytes()).isEqualTo(9);
  }

  // ---------- Hostile repositories ----------

  @Test
  void aCircleOfDeclarationsAndPathsOutsideTheRepositoryAreHarmless() {
    files.put("a/pom.xml", pom("a", "<modules><module>../b</module><module>.</module></modules>"));
    files.put(
        "b/pom.xml",
        pom(
            "b",
            "<modules><module>../a</module><module>../../../etc</module>"
                + "<module>/etc</module></modules>"));

    ProjectMap map = map();

    assertThat(module(map, "b/pom.xml").parent()).isEqualTo("a/pom.xml");
    assertThat(module(map, "a/pom.xml").parent()).isNull();
  }

  @Test
  void limitsAreReportedNotSilent() {
    IntStream.range(0, ModuleMapper.MAX_MODULES + 5)
        .forEach(i -> files.put("m%04d/pom.xml".formatted(i), pom("m" + i, "")));

    ProjectMap map = map();

    assertThat(map.modules()).hasSize(ModuleMapper.MAX_MODULES);
    assertThat(map.truncated()).isTrue();

    files.clear();
    files.put(
        "package.json",
        IntStream.range(0, ModuleMapper.MAX_ENTRIES + 1)
            .mapToObj(i -> "\"d" + i + "\":\"1\"")
            .collect(Collectors.joining(",", "{\"dependencies\":{", "}}")));
    map = map();
    assertThat(map.modules().getFirst().dependencies()).hasSize(ModuleMapper.MAX_ENTRIES);
    assertThat(map.truncated()).isTrue();
  }

  @Test
  void manifestsBuiltToBeSlowAreReadInLinearTime() {
    int size = 250_000;
    files.put("deep/pom.xml", "<a>".repeat(size / 3));
    files.put("wide/pom.xml", "<project>" + "<modules/>".repeat(size / 10) + "</project>");
    files.put("nested/package.json", "[".repeat(size));
    files.put("nested2/pyproject.toml", "a = " + "[".repeat(size));
    files.put("keys/pyproject.toml", "a." + "b.".repeat(size / 2) + "c = 1");
    files.put("commas/build.gradle", "include 'a'," + "\n".repeat(size));
    files.put("braces/build.gradle", "a{".repeat(size / 2));
    files.put("quotes/build.gradle", "dependencies {" + "'".repeat(size));
    files.put("words/build.gradle", "dependencies {\n" + "a ".repeat(size / 2) + "}");
    files.put("req/requirements.txt", "a".repeat(size) + "\n" + "[".repeat(size));
    String stars = "\"" + "*a".repeat(100) + "/**/".repeat(100) + "b\",";
    files.put(
        "globs/package.json",
        "{\"workspaces\":[" + stars.repeat(400) + "\"" + "a".repeat(100) + "\"]}");
    IntStream.range(0, 400)
        .forEach(i -> files.put("globs/" + "a".repeat(200) + i + "/package.json", "{}"));

    ProjectMap map = assertTimeoutPreemptively(Duration.ofSeconds(20), this::map);

    assertThat(module(map, "nested/package.json").error()).startsWith("not valid JSON");
    assertThat(module(map, "nested2/pyproject.toml").error()).startsWith("not valid TOML");
  }

  @ParameterizedTest
  @CsvSource({
    "packages/*, packages/ui, true",
    "packages/*, packages/ui/src, false",
    "packages/**, packages/ui/src, true",
    "**/ui, packages/a/ui, true",
    "**/ui, ui, true",
    "libs/a?c, libs/abc, true",
    "libs/*-core, libs/shop-core, true",
    "libs/*-core, libs/shop-cli, false",
    "a/**/b/*/c, a/x/b/y/b/z/c, true"
  })
  void matchesWorkspaceGlobs(String glob, String path, boolean matches) {
    assertThat(RepositoryPaths.matches(glob, path)).isEqualTo(matches);
  }
}
