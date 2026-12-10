# docgen-ai

Engine Python do DocGen (FastAPI + Pydantic). É um processo iniciado, controlado e encerrado pela
aplicação Java (ADR 0004); não inicia trabalho por conta própria.

**Status:** Fase 04 — contrato `engine-api` 1.1 implementado (handshake, health, shutdown,
cancelamento e a pipeline de eco). Ainda não há provedor de modelo real: o Ollama entra na Fase 05,
e até lá o `health` responde `degraded`.

## Estrutura

| Caminho | Conteúdo |
|---|---|
| `src/docgen_ai/contract.py` | Modelos Pydantic do contrato (`contracts/engine-api/v1`). |
| `src/docgen_ai/security.py` | Guarda ASGI à frente de todas as rotas: `Host`, token e limite de 1 MiB. |
| `src/docgen_ai/api.py` | Rotas `/v1`. |
| `src/docgen_ai/runtime.py` | Handshake por stdin/stdout, bind em `127.0.0.1:0`, saída ao fechar o stdin. |
| `src/docgen_ai/operations.py` | Operações em execução (em memória) para cancelamento. |
| `src/docgen_ai/pipelines/echo.py` | Pipeline de diagnóstico, sem modelo. |
| `src/docgen_ai/providers/fake.py` | Provedor falso usado pela pipeline de eco. |
| `tests/contract` | Exemplos e esquemas do contrato contra os modelos e as rotas. |
| `tests/unit` | Segurança, rotas, cancelamento e handshake. |
| `tests/integration` | Processo real, falando com a engine como o Java fala. |

## Desenvolvimento

Requer [uv](https://docs.astral.sh/uv/) (D-08). O uv instala o Python 3.13 fixado em
`.python-version`.

```bash
uv sync --locked
uv run ruff check && uv run ruff format --check
uv run mypy
uv run pytest
```

A engine não é executada à mão no dia a dia: o Java a inicia. Para testar o protocolo, os testes de
`tests/integration` fazem o papel do Java. Com `DOCGEN_ENGINE_COMMAND` apontando para um executável,
os mesmos testes rodam contra a engine empacotada.

## Empacotamento (D-09)

```bash
infrastructure/packaging/engine/build.sh
```

Gera `docgen-ai/target/engine/docgen-engine/` com PyInstaller, em pasta única (sem extração
temporária a cada início). No Linux: 51 MB e pronta em cerca de 0,45 s. O CI repete o build e os
testes de integração no Linux, Windows e macOS.

## Regras

- Escuta apenas em `127.0.0.1`; todas as rotas exigem o token, inclusive o `health`.
- Não lê o disco do usuário (D-05): recebe do Java o conteúdo já filtrado.
- Não acessa o banco H2 nem grava arquivos persistentes.
- Não executa comandos (`subprocess`, `os.system`, `eval`, `exec` proibidos em `src/`).
- O token nunca aparece em log, argumento de linha de comando ou variável de ambiente.

Referências: [contrato](../contracts/engine-api/v1/), [arquitetura geral](../docs/arquitetura/arquitetura-geral.md),
[padrões](../docs/desenvolvimento/padroes.md).
