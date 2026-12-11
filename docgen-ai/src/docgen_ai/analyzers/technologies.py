"""Technologies detected from manifests and repository structure, each with its evidence."""

from collections import defaultdict
from collections.abc import Sequence
from pathlib import PurePosixPath

from docgen_ai.contract import ContextFile, ManifestFacts, Technology

# Dependency name (exact, or prefix ending in ":" / "/") -> technology.
DEPENDENCY_TECHNOLOGIES: dict[str, str] = {
    "org.springframework.boot:": "Spring Boot",
    "org.springframework:": "Spring Framework",
    "org.openjfx:": "JavaFX",
    "org.junit.jupiter:": "JUnit 5",
    "junit:junit": "JUnit 4",
    "org.hibernate.orm:": "Hibernate",
    "org.flywaydb:": "Flyway",
    "com.h2database:h2": "H2 Database",
    "org.postgresql:postgresql": "PostgreSQL",
    "com.mysql:mysql-connector-j": "MySQL",
    "io.quarkus:": "Quarkus",
    "io.micronaut:": "Micronaut",
    "react": "React",
    "react-dom": "React",
    "next": "Next.js",
    "vue": "Vue.js",
    "nuxt": "Nuxt",
    "@angular/core": "Angular",
    "svelte": "Svelte",
    "express": "Express",
    "@nestjs/core": "NestJS",
    "typescript": "TypeScript",
    "vite": "Vite",
    "webpack": "webpack",
    "jest": "Jest",
    "vitest": "Vitest",
    "electron": "Electron",
    "fastapi": "FastAPI",
    "django": "Django",
    "flask": "Flask",
    "pydantic": "Pydantic",
    "sqlalchemy": "SQLAlchemy",
    "pytest": "pytest",
    "numpy": "NumPy",
    "pandas": "pandas",
    "scikit-learn": "scikit-learn",
    "torch": "PyTorch",
    "tensorflow": "TensorFlow",
    "uvicorn": "Uvicorn",
}
ECOSYSTEM_TECHNOLOGIES = {"maven": "Maven", "npm": "npm", "python": "Python packaging"}
FILE_TECHNOLOGIES: dict[str, str] = {
    "Dockerfile": "Docker",
    "docker-compose.yml": "Docker Compose",
    "docker-compose.yaml": "Docker Compose",
    "compose.yml": "Docker Compose",
    "compose.yaml": "Docker Compose",
    "build.gradle": "Gradle",
    "build.gradle.kts": "Gradle",
    "settings.gradle": "Gradle",
    "settings.gradle.kts": "Gradle",
    "go.mod": "Go modules",
    "Cargo.toml": "Cargo",
    "tsconfig.json": "TypeScript",
    "uv.lock": "uv",
    "poetry.lock": "Poetry",
    "mvnw": "Maven Wrapper",
    "gradlew": "Gradle Wrapper",
    "Makefile": "Make",
}
MAX_EVIDENCE = 10


def _dependency_technology(name: str) -> str | None:
    lowered = name.lower()
    for key, technology in DEPENDENCY_TECHNOLOGIES.items():
        if key.endswith((":", "/")):
            if lowered.startswith(key):
                return technology
        elif lowered == key:
            return technology
    return None


def detect_technologies(
    files: Sequence[ContextFile], manifests: Sequence[ManifestFacts]
) -> list[Technology]:
    evidence: dict[str, list[str]] = defaultdict(list)

    def add(technology: str, path: str) -> None:
        paths = evidence[technology]
        if path not in paths and len(paths) < MAX_EVIDENCE:
            paths.append(path)

    for manifest in manifests:
        if manifest.error is None:
            add(ECOSYSTEM_TECHNOLOGIES[manifest.ecosystem], manifest.path)
        for dependency in manifest.dependencies:
            technology = _dependency_technology(dependency.name)
            if technology:
                add(technology, manifest.path)
    for file in files:
        path = PurePosixPath(file.path)
        technology = FILE_TECHNOLOGIES.get(path.name)
        if technology:
            add(technology, file.path)
        if path.name.startswith("Dockerfile."):
            add("Docker", file.path)
        parts = path.parts
        if (
            len(parts) >= 3
            and parts[-3:-1] == (".github", "workflows")
            and path.suffix in {".yml", ".yaml"}
        ):
            add("GitHub Actions", file.path)
    return sorted(
        (Technology(name=name, evidence=paths) for name, paths in evidence.items()),
        key=lambda technology: technology.name.lower(),
    )
