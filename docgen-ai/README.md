# docgen-ai

Engine Python do DocGen (FastAPI + Pydantic): integração com modelos locais, análise,
processamento de documentos e pipelines. É um processo iniciado, controlado e encerrado pela
aplicação Java (ADR 0004).

**Status:** vazio. A implementação começa na Fase 04 (EP-03) e os pipelines na Fase 05.

## Responsabilidades

- API `/v1` conforme [`contracts/engine-api/v1`](../contracts/engine-api/v1/).
- Provedores de modelo (`ModelProvider`, `OllamaProvider`, `FakeProvider` — ADR 0005).
- Analisadores determinísticos e pipelines de IA.
- Validação de saídas estruturadas.

## Regras

- Escuta apenas em `127.0.0.1`; todas as rotas exigem o token interno.
- Não acessa o banco H2 nem grava arquivos persistentes.
- Não executa comandos (`subprocess`, `eval`, `exec` proibidos).
- Não inicia trabalho sem requisição do Java.

Referências: [arquitetura geral](../docs/arquitetura/arquitetura-geral.md), [padrões](../docs/desenvolvimento/padroes.md).
