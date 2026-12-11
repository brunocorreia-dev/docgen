"""Deterministic analyzers over a context package (EP06-T01 to EP06-T03)."""

from docgen_ai.analyzers import extract_facts
from docgen_ai.analyzers.languages import count_lines, language_of
from docgen_ai.analyzers.manifests import read_manifests
from docgen_ai.contract import ContextFile


def f(path: str, content: str = "") -> ContextFile:
    return ContextFile(path=path, content=content)


POM = """<?xml version="1.0"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <parent><groupId>org.example</groupId><artifactId>parent</artifactId><version>2.0</version></parent>
  <artifactId>app</artifactId>
  <dependencies>
    <dependency>
      <groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter</artifactId>
    </dependency>
    <dependency>
      <groupId>org.junit.jupiter</groupId><artifactId>junit-jupiter</artifactId>
      <version>${junit.version}</version><scope>test</scope>
    </dependency>
  </dependencies>
</project>
"""


def test_counts_files_and_lines_per_language() -> None:
    facts = extract_facts(
        [
            f("src/A.java", "class A {}\n"),
            f("src/B.java", "class B {\n}\n"),
            f("app.py", "print(1)"),
            f("LICENSE", "text"),
            f("Dockerfile", "FROM scratch\n"),
        ]
    )

    assert [(s.name, s.files, s.lines) for s in facts.languages] == [
        ("Java", 2, 3),
        ("Dockerfile", 1, 1),
        ("Python", 1, 1),
    ]


def test_language_detection_and_line_counting_edges() -> None:
    assert language_of("web/App.TSX") == "TypeScript"
    assert language_of("Dockerfile.dev") == "Dockerfile"
    assert language_of("README") is None
    assert count_lines("") == 0
    assert count_lines("a\nb") == 2
    assert count_lines("a\nb\n") == 2


def test_reads_maven_coordinates_and_dependencies_as_declared() -> None:
    [manifest] = read_manifests([f("pom.xml", POM)])

    assert manifest.ecosystem == "maven"
    assert manifest.name == "org.example:app"
    assert manifest.version == "2.0"
    assert [(d.name, d.version, d.scope) for d in manifest.dependencies] == [
        ("org.springframework.boot:spring-boot-starter", None, "compile"),
        ("org.junit.jupiter:junit-jupiter", "${junit.version}", "test"),
    ]


def test_refuses_pom_with_entity_declarations() -> None:
    bomb = (
        '<?xml version="1.0"?><!DOCTYPE lolz [<!ENTITY lol "lol">'
        '<!ENTITY lol2 "&lol;&lol;&lol;">]><project>&lol2;</project>'
    )

    [manifest] = read_manifests([f("pom.xml", bomb)])

    assert manifest.error is not None
    assert "DOCTYPE" in manifest.error
    assert manifest.dependencies == []


def test_malformed_manifests_are_reported_not_fatal() -> None:
    manifests = read_manifests(
        [
            f("pom.xml", "<project><unclosed></project>"),
            f("web/package.json", "{not json"),
            f("pyproject.toml", "[project\nname="),
            f("other/package.json", "[1, 2]"),
        ]
    )

    assert [(m.path, m.ecosystem, m.error is not None) for m in manifests] == [
        ("pom.xml", "maven", True),
        ("web/package.json", "npm", True),
        ("pyproject.toml", "python", True),
        ("other/package.json", "npm", True),
    ]


def test_reads_npm_sections_with_their_scope() -> None:
    [manifest] = read_manifests(
        [
            f(
                "package.json",
                '{"name": "web", "version": "1.2.3", "dependencies": {"react": "^19.0.0"},'
                ' "devDependencies": {"vite": "7.1.0"}, "peerDependencies": {"x": 1}}',
            )
        ]
    )

    assert (manifest.name, manifest.version) == ("web", "1.2.3")
    assert [(d.name, d.version, d.scope) for d in manifest.dependencies] == [
        ("react", "^19.0.0", "runtime"),
        ("vite", "7.1.0", "dev"),
        ("x", None, "peer"),
    ]


def test_reads_pyproject_dependencies_extras_groups_and_poetry() -> None:
    [manifest] = read_manifests(
        [
            f(
                "pyproject.toml",
                """
[project]
name = "svc"
version = "0.1.0"
dependencies = ["fastapi[standard]>=0.115; python_version >= '3.12'", "pydantic"]
[project.optional-dependencies]
db = ["sqlalchemy==2.0.0"]
[dependency-groups]
dev = ["pytest>=8", {include-group = "lint"}]
[tool.poetry.dependencies]
python = "^3.12"
requests = {version = "^2.32"}
""",
            )
        ]
    )

    assert (manifest.name, manifest.version) == ("svc", "0.1.0")
    assert [(d.name, d.version, d.scope) for d in manifest.dependencies] == [
        ("fastapi", ">=0.115", "runtime"),
        ("pydantic", None, "runtime"),
        ("sqlalchemy", "==2.0.0", "extra:db"),
        ("pytest", ">=8", "group:dev"),
        ("requests", "^2.32", "runtime"),
    ]


def test_reads_requirements_files_and_skips_options_and_urls() -> None:
    [manifest] = read_manifests(
        [
            f(
                "requirements-dev.txt",
                "# tools\n-r base.txt\nflask==3.1.0  # web\ngit+https://x/y.git\n\nnumpy\n",
            )
        ]
    )

    assert [(d.name, d.version) for d in manifest.dependencies] == [
        ("flask", "==3.1.0"),
        ("numpy", None),
    ]


def test_every_technology_points_to_its_evidence() -> None:
    facts = extract_facts(
        [
            f("pom.xml", POM),
            f("web/package.json", '{"dependencies": {"react": "19", "react-dom": "19"}}'),
            f("Dockerfile", "FROM x"),
            f(".github/workflows/ci.yml", "on: push"),
            f("docs/workflows/notes.yml", "x: 1"),
        ]
    )

    technologies = {t.name: t.evidence for t in facts.technologies}
    assert technologies == {
        "Docker": ["Dockerfile"],
        "GitHub Actions": [".github/workflows/ci.yml"],
        "JUnit 5": ["pom.xml"],
        "Maven": ["pom.xml"],
        "npm": ["web/package.json"],
        "React": ["web/package.json"],
        "Spring Boot": ["pom.xml"],
    }
