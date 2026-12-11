# docgen-ai

Engine Python do DocGen (FastAPI + Pydantic). É um processo iniciado, controlado e encerrado pela
aplicação Java (ADR 0004); não inicia trabalho por conta própria.

**Status:** Fase 05 em andamento — contrato `engine-api` 1.2 implementado: provedor Ollama (só
loopback), gerenciamento de modelos, teste de inferência, análise de código com fatos
determinísticos e map-reduce, rascunhos de README/ARCHITECTURE e chat sem estado. Tudo testado
com o `FakeProvider`; a execução real com Ollama é um teste manual marcado (`-m ollama`). O
`health` responde `degraded` enquanto o Ollama não estiver acessível.

## Estrutura

| Caminho | Conteúdo |
|---|---|
| `src/docgen_ai/contract.py` | Modelos Pydantic do contrato (`contracts/engine-api/v1`). |
| `src/docgen_ai/security.py` | Guarda ASGI à frente de todas as rotas: `Host`, token e limite de 1 MiB. |
| `src/docgen_ai/api.py` | Rotas `/v1`. |
| `src/docgen_ai/runtime.py` | Handshake por stdin/stdout, bind em `127.0.0.1:0`, saída ao fechar o stdin. |
| `src/docgen_ai/operations.py` | Operações em execução (em memória) para cancelamento. |
| `src/docgen_ai/providers/base.py` | Interface `ModelProvider` e erros mapeados para códigos do contrato. |
| `src/docgen_ai/providers/ollama.py` | `OllamaProvider`: API HTTP do Ollama em loopback, sem proxy nem redirecionamento. |
| `src/docgen_ai/providers/fake.py` | `FakeProvider` programável (respostas, erros, atrasos) e fonte da pipeline de eco. |
| `src/docgen_ai/analyzers/` | Fatos determinísticos: linguagens, manifestos (Maven, npm, Python) e tecnologias com evidência. |
| `src/docgen_ai/prompts/` | Prompts versionados; a versão volta em `provenance.prompt_version`. |
| `src/docgen_ai/pipelines/runner.py` | Numeração dos eventos, batimentos `waiting_for_model`, cancelamento e mapeamento de erros. |
| `src/docgen_ai/pipelines/generation.py` | Saída estruturada validada com Pydantic e novas tentativas limitadas. |
| `src/docgen_ai/pipelines/context.py`, `digest.py` | Orçamento de tokens, divisão do contexto e map-reduce; delimitadores aleatórios contra prompt injection. |
| `src/docgen_ai/pipelines/*.py` | Eco, teste de inferência, download de modelo, análise de código, documentos e chat. |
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

Teste manual com um Ollama real (fora do CI), com um modelo já instalado:

```bash
DOCGEN_OLLAMA_MODEL=qwen2.5-coder:1.5b uv run pytest -m ollama
```

A engine não é executada à mão no dia a dia: o Java a inicia. O argumento `--fake-provider` troca
o Ollama pelo provedor falso; os testes ponta a ponta do Java o usam para exercitar todas as
pipelines sem modelo. Para testar o protocolo, os testes de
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
- Fala com o Ollama apenas em loopback (D-23), ignorando variáveis de proxy; o endereço vem do
  handshake e qualquer outro é recusado.
- Conteúdo de arquivos e respostas do modelo são dados não confiáveis: vão entre delimitadores
  com marcador aleatório e toda saída estruturada é validada; nada é "consertado" em silêncio.
- Não lê o disco do usuário (D-05): recebe do Java o conteúdo já filtrado.
- Não acessa o banco H2 nem grava arquivos persistentes.
- Não executa comandos (`subprocess`, `os.system`, `eval`, `exec` proibidos em `src/`).
- O token nunca aparece em log, argumento de linha de comando ou variável de ambiente.

Referências: [contrato](../contracts/engine-api/v1/), [arquitetura geral](../docs/arquitetura/arquitetura-geral.md),
[padrões](../docs/desenvolvimento/padroes.md).
