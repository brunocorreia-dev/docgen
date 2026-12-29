# DocGen

[Português (BR) <img src="docs/assets/flag-br.svg" alt="Bandeira do Brasil" height="14">](README.pt-BR.md) | [English (US) <img src="docs/assets/flag-us.svg" alt="Flag of the United States" height="14">](README.md)

DocGen is a local environment for software engineering work, used from the **command line**, with
AI models that run **on your own computer**. It maps and analyzes a repository, turns a request
into a plan for you to approve, and keeps a memory of your projects, without sending code,
documents or conversations to external services.

> **Status: in development, no release published yet.** DocGen is changing from a desktop
> application into a command-line platform with a local API, specialized agents and a Web GUI
> ([ADR 0011](docs/adr/0011-plataforma-cli-first-com-gui-web.md)). Everything in the table below
> works, and is built and tested in CI on Windows, macOS and Linux. The quality of the plans and of
> the code changes has not been measured with real models yet. An agent reviews each result, but it
> can miss problems: the decision is always yours. The next steps are in the
> [roadmap](docs/implementation/backend-roadmap.md).

## What works today

| Area | Commands | What it does |
|---|---|---|
| Projects | `docgen project` | Registers local repositories and searches their code. Ignored and sensitive files stay out. |
| Architecture | `docgen architecture` | Maps modules, dependencies, technologies and entry points, without a model. |
| Analysis | `docgen analyze` | Writes a report on the project with a local model, and lists the files the model received. |
| Planning | `docgen plan`, `docgen agent` | Agents read the project and propose a plan with steps, risks and acceptance criteria. You approve it or say what to change. |
| Execution | `docgen execute`, `docgen operation` | An agent follows the approved plan and shows each change as a diff. Nothing is written until you say yes. |
| Review and debugging | `docgen review`, `docgen debug` | Agents review the result, and look for the cause when a test fails. A correction only happens if you accept it. |
| Project commands | `docgen project command` | Declares the commands DocGen may run, such as the tests. Off by default. They run with your privileges: DocGen is not a sandbox. |
| Tasks | `docgen task` | Keeps every request with its history. An interrupted task can be resumed. |
| Memory | `docgen memory` | Keeps preferences, decisions and project context in the local database or in an Obsidian vault. Agents can only propose notes. |
| Local server | `docgen serve` | Serves the REST API and real-time events on `127.0.0.1`. |
| Day to day | `docgen workspace`, `docgen doctor` | Shows what waits for you, checks the installation and the machine, and says what to do. |
| Backup | `docgen backup` | Copies the local database and restores it into a new folder. |

```bash
docgen project add .
docgen plan "Add a health endpoint that returns the version" --model <model>
docgen plan approve <task> --version 1
docgen project allow-writes
docgen execute <task>
```

Planning, execution, review and analysis need [Ollama](https://ollama.com) running, with the model already downloaded.
To install DocGen and start, see the [first steps](docs/usuario/primeiros-passos.md) (in Portuguese).

There are two graphical interfaces:

- **Web GUI** ([`gui/`](gui/), React and TypeScript): in development. It uses the local API, and DocGen
  does not open it by itself yet.
- **Desktop application** (JavaFX): the first interface, with chat, requirements and document
  generation. It still works, gets no new features, and will be removed once the Web GUI covers
  the same tasks.

## Design

- **Java 21** core (Spring Boot, with H2 + Flyway for local persistence): the authority over
  application state, files, security and agents. The command line (Picocli) and the REST API use
  the same services.
- **Python** engine (FastAPI + Pydantic): a separate local process, started and controlled by
  the Java application, responsible for model integration, analysis and document generation.
- **Ollama** as the first local model runtime. No remote LLM providers.
- Communication only over `127.0.0.1`, authenticated with a token created at each start.
- Encrypted local database, with its key in the key store of the operating system when there is one.
- Every AI result is a draft: nothing is written to your repository without explicit review
  and confirmation.

## Principles

Local-first · privacy · free to use · open source · secure by default · transparency about
what the AI sees · human review of every AI output.

## Documentation

Project documentation is written in Brazilian Portuguese (pt-BR):

- [Documentation index](docs/README.md)
- [Command-line guide](docs/cli/README.md)
- [First steps](docs/usuario/primeiros-passos.md) and [troubleshooting](docs/usuario/solucao-de-problemas.md)
- [Installation, update and uninstall](docs/usuario/instalacao.md)
- [Changelog](CHANGELOG.md)
- [Vision and scope](docs/produto/visao-e-escopo.md)
- [Architecture](docs/architecture/target-architecture.md)
- [Architecture decision records](docs/adr/README.md)
- [Roadmap](docs/implementation/backend-roadmap.md)
- [Local API contract](docs/api/openapi.yaml) (English)
- [Engine API contract v1](contracts/engine-api/v1/openapi.yaml)

## Contributing and security

- [Contributing guide](CONTRIBUTING.md) (pt-BR)
- [Security policy](SECURITY.md) (pt-BR): report vulnerabilities privately, never in public issues.

## License

Copyright 2026 Bruno Correia. Licensed under the [Apache License 2.0](LICENSE).
