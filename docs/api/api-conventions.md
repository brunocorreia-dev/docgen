# DocGen — Convenções da API local

| Campo | Valor |
|---|---|
| Documento | Convenções normativas da API `/api/v1` |
| Status | **Rascunho** (contrato `0.1.0-draft`) |
| Data | 2026-12-19 |
| Relacionados | [openapi.yaml](openapi.yaml), [Integração com o Frontend](frontend-integration.md), [ADR 0012](../adr/0012-api-rest-local.md), [Changelog do contrato](CHANGELOG.md) |

O [openapi.yaml](openapi.yaml) é a fonte da verdade. Este documento explica as regras que valem
para todos os endpoints, para que nenhum precise repeti-las.

## 1. Versão e compatibilidade

- Prefixo **`/api/v1`**. Uma mudança incompatível cria `/api/v2`, que convive com a v1 por pelo
  menos uma versão do DocGen.
- O contrato tem versão própria (`info.version`, SemVer). Enquanto for `0.x`, operações marcadas
  com `x-status: draft` ainda podem mudar; cada mudança é registrada no [CHANGELOG](CHANGELOG.md)
  e avisada ao Frontend antes do merge.
- **São compatíveis** (MINOR): endpoint novo, campo opcional novo na requisição, campo novo na
  resposta, valor novo de enum **em resposta** quando documentado como extensível (`EventType`,
  `code` de erro).
- **São incompatíveis** (MAJOR): remover ou renomear endpoint ou campo, mudar tipo, tornar
  obrigatório um campo de requisição, remover valor de enum, mudar o significado de um estado.
- Clientes **ignoram campos desconhecidos** nas respostas e nos eventos.

## 2. Nomes e formatos

| Item | Regra | Exemplo |
|---|---|---|
| Caminhos | Substantivos no plural, `kebab-case`, no máximo dois níveis de recurso | `/projects/{projectId}/inspection` |
| Ações que não são CRUD | Sub-recurso com verbo, sempre `POST` | `POST /tasks/{taskId}/approve` |
| Campos JSON | `camelCase` | `repositoryWriteAllowed` |
| Enums | `UPPER_SNAKE_CASE` | `WAITING_APPROVAL` |
| Tipos de evento | `dominio.acao` em `snake_case` | `task.state_changed` |
| Identificadores | UUID (versão 4) gerado pelo servidor; ids de evento são ordenáveis | `9b2e4c11-…` |
| Instantes | ISO 8601 em UTC, com `Z` | `2026-12-19T14:10:41Z` |
| Nulos | Campo opcional ausente ou `null` têm o mesmo significado; o servidor sempre envia os campos `required` | — |
| Caminhos de arquivo | Absolutos para a raiz do repositório; relativos à raiz, com `/`, para arquivos dentro dele | `src/main/App.java` |

## 3. Métodos e códigos HTTP

| Situação | Código |
|---|---|
| Leitura com sucesso | `200` |
| Criação | `201` com `Location` e o recurso no corpo |
| Ação aceita que termina em segundo plano | `202` com o estado atual; o fim chega por evento |
| Sucesso sem corpo | `204` |
| Requisição inválida | `400` `VALIDATION_FAILED` |
| Sem token, cookie ou código válido | `401` `UNAUTHENTICATED` |
| `Host` ou `Origin` recusados | `403` `FORBIDDEN_ORIGIN` |
| Ação reservada à CLI, pedida por um navegador (com a sessão ou com o token do proxy de desenvolvimento) | `403` `TOKEN_REQUIRED` |
| Recurso inexistente | `404` `NOT_FOUND` |
| Conflito com o estado atual | `409` (`INVALID_STATE`, `APPROVAL_OUTDATED`, `RESUME_CONFLICT`, `PROJECT_EXISTS`, `REPOSITORY_UNAVAILABLE`, `TASK_ACTIVE`, `MODEL_NOT_CHOSEN`, `WRITE_NOT_ALLOWED`, `NOTE_EXISTS`, `NOTE_CONFLICT`, `NOTE_READ_ONLY`, `VAULT_NOT_CONNECTED`, `VAULT_UNAVAILABLE`) |
| Corpo grande demais | `413` `PAYLOAD_TOO_LARGE` |
| Muitas requisições | `429` `RATE_LIMITED`, com `Retry-After` |
| Dependência indisponível (engine, Ollama) | `503` `DEPENDENCY_UNAVAILABLE` |
| Erro inesperado | `500` `INTERNAL_ERROR`, sem detalhe interno |

`PATCH` usa semântica de *merge*: só os campos enviados mudam.

Um vault que não pode ser usado é `409 VAULT_UNAVAILABLE`, não `503`: a causa está no computador do
usuário (um disco desconectado, um servidor iniciado sem locale UTF-8), e tentar de novo sem mudar nada não resolve. `503` fica para os
processos que o DocGen inicia e espera que voltem sozinhos, a engine e o Ollama.

## 4. Erros

Todo erro usa **Problem Details** (RFC 9457), `Content-Type: application/problem+json`:

```json
{
  "type": "https://docgen.local/problems/validation-failed",
  "title": "Invalid request",
  "status": 400,
  "detail": "One or more fields are invalid.",
  "code": "VALIDATION_FAILED",
  "traceId": "6f1c2a9e0b7d4e33",
  "errors": [{ "field": "path", "message": "must be an existing directory" }]
}
```

- O cliente decide pelo **`code`**, nunca por `title` ou `detail`, que podem mudar de texto.
- `traceId` aparece no log do servidor; a GUI pode mostrá-lo para relato de problemas.
- Nenhuma resposta de erro contém stack trace, caminho interno do servidor ou conteúdo de arquivo.
- `type` é um identificador; a URL não precisa responder.

## 5. Validação

- Todo corpo é validado (Bean Validation) antes de chegar ao serviço; campos desconhecidos no corpo
  são recusados (`additionalProperties: false` no contrato).
- Textos têm tamanho máximo declarado no contrato; o servidor recusa o que passar.
- Caminhos de repositório são conferidos no servidor (diretório existente, legível, real após
  resolver links). O cliente não precisa nem deve normalizá-los.

## 6. Listas

- **Paginação por cursor**: `?limit=25&cursor=<nextCursor>`. `limit` vai de 1 a 100 (padrão 25).
  A resposta é `{ "items": [...], "nextCursor": "..." | null }`; `null` indica a última página.
- O cursor é opaco: o cliente não o interpreta nem o constrói.
- **Ordenação**: `sort=<campo>&order=asc|desc`, só nos campos listados em cada endpoint.
- **Filtros**: parâmetros nomeados, documentados por endpoint (`projectId`, `state`, `q`). Filtros
  com vários valores repetem o parâmetro (`?state=EXECUTING&state=VALIDATING`).

## 7. Limites

| Limite | Valor inicial |
|---|---|
| Corpo de requisição | 1 MiB |
| Taxa por sessão | 20 requisições/s, rajada de 40 |
| Conexões SSE simultâneas por sessão | 4 |
| Tempo máximo de uma requisição síncrona | 30 s (o que demora mais vira tarefa ou operação com eventos) |

Os valores podem subir; nunca diminuem sem aviso no CHANGELOG.

## 8. Segurança

Resumo do [ADR 0012](../adr/0012-api-rest-local.md); o passo a passo para a GUI está em
[frontend-integration.md](frontend-integration.md#1-sessão).

- Servidor só em `127.0.0.1`.
- Toda rota exige autenticação, exceto `GET /system/health` e `POST /session`.
- `Host` conferido em toda requisição; `Origin` conferido em `POST`, `PATCH`, `PUT` e `DELETE`.
- Sem CORS: a GUI é servida pela mesma origem da API.
