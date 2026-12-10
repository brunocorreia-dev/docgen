# DocGen

DocGen is a desktop application that supports software engineering work with AI models that
run **locally**. It is being designed to analyze local repositories, organize requirements,
support architecture planning and generate technical documentation, without sending code,
documents or conversations to external services.

> **Status: planning (Phase 01).** There is no product code yet and no release. Everything
> below describes the planned design, not existing features.

## Planned design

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
- [Vision and scope](docs/produto/visao-e-escopo.md)
- [Architecture](docs/arquitetura/arquitetura-geral.md)
- [Architecture decision records](docs/adr/README.md)
- [Implementation plan](docs/planejamento/plano-de-implementacao.md)
- [Engine API contract (draft)](contracts/engine-api/v1/openapi.yaml)

## Contributing and security

- [Contributing guide](CONTRIBUTING.md) (pt-BR)
- [Security policy](SECURITY.md) (pt-BR): report vulnerabilities privately, never in public issues.

## License

Copyright 2026 Bruno Correia. Licensed under the [Apache License 2.0](LICENSE).
