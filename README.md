# DocGen

[🇧🇷 Português](README.pt-BR.md) | 🇺🇸 English

DocGen is a desktop application that supports software engineering work with AI models that
run **locally**. It analyzes local repositories, generates technical documentation and answers
questions about a project in a chat, without sending code, documents or conversations to external
services. Requirements engineering (v0.2) and architecture planning (v0.3) are next on the
[roadmap](docs/produto/visao-e-escopo.md).

> **Status: in development, first release (0.1) in preparation.** All eight phases of the
> [implementation plan](docs/planejamento/plano-de-implementacao.md) are implemented: the desktop
> application, the local AI engine, code analysis, document generation, chat, the security audit
> and the installers (`.msi`, `.dmg`, `.deb`, with SHA-256 checksums), built and smoke-tested in CI
> on Windows, macOS and Linux. Still open before the release: an end-to-end run with Ollama on a
> clean machine of each system. Installers are not signed yet.

## Design

- **Java 21** application: JavaFX desktop UI and Spring Boot backend in a single JVM, with
  H2 + Flyway for local persistence. Java is the authority over application state, files and
  security.
- **Python** engine (FastAPI + Pydantic): a separate local process, started and controlled by
  the Java application, responsible for model integration, analysis and document generation.
- **Ollama** as the first local model runtime. No remote LLM providers.
- Communication only over `127.0.0.1`, authenticated with a per-session token.
- Every AI result is a draft: nothing is written to your repository without explicit review
  and confirmation.

## Principles

Local-first · privacy · free to use · open source · secure by default · transparency about
what the AI sees · human review of every AI output.

## Documentation

Project documentation is written in Brazilian Portuguese (pt-BR):

- [Documentation index](docs/README.md)
- [Installation, first steps and uninstall](docs/usuario/instalacao.md) (Portuguese)
- [Changelog](CHANGELOG.md) (Portuguese)
- [Vision and scope](docs/produto/visao-e-escopo.md)
- [Architecture](docs/arquitetura/arquitetura-geral.md)
- [Architecture decision records](docs/adr/README.md)
- [Implementation plan](docs/planejamento/plano-de-implementacao.md)
- [Engine API contract v1](contracts/engine-api/v1/openapi.yaml)

## Contributing and security

- [Contributing guide](CONTRIBUTING.md) (pt-BR)
- [Security policy](SECURITY.md) (pt-BR): report vulnerabilities privately, never in public issues.

## License

Copyright 2026 Bruno Correia. Licensed under the [Apache License 2.0](LICENSE).
