# DocGen — Integração com a API do Backend

| Campo | Valor |
|---|---|
| Documento | Camada de comunicação HTTP/SSE e mapeamento de contratos |
| Status | **Alinhado aos contratos `0.6.0-draft` (em `main`, fase B7.2) e `0.7.0-draft` (PR #61 em revisão, fase B7.3) para aprovações de operações (`PLAN` / `CHANGE_SET` / `DELETION` / `COMMAND` / `CORRECTION`) e revisões por tarefa (`/tasks/{taskId}/reviews`)** |
| Relacionados | [Arquitetura do Frontend](architecture.md), [Design System](design-system.md), [Roadmap](implementation-roadmap.md) |

---

## 1. Situação atual dos contratos no repositório

O contrato oficial da API local publicado em `main` (`docs/api/`) está na versão **`0.6.0-draft`** (fases B4–B7.2), e a branch `backend` (PR #61 em revisão) introduz **`0.7.0-draft`** (fase B7.3):

| Arquivo de contrato | Status | Ação no Frontend |
|---|---|---|
| `docs/api/openapi.yaml` (`0.6.0-draft` em `main`) | **Publicado (B4–B7.2)** — acrescenta Executions, Operations (`GET /tasks/{id}/operations`, `GET /tasks/{id}/operations/{number}`), `kind: OPERATION` em `approve`/`reject` (`CHANGE_SET`, `DELETION`, `COMMAND`), `execute`, `replan`, `commands` (leitura) e agente `executor`. | **Integrado no cliente HTTP, adaptadores Zod e UI de aprovação** (`TaskDetailPage`, `PendingApprovalPanel`, `approvalModel`, `openapiAdapters.ts`, `docgenClient.ts`). |
| `docs/api/openapi.yaml` (`0.7.0-draft` na branch `backend`, PR #61) | **Em revisão (B7.3)** — acrescenta `Operation.kind: CORRECTION` (`VERIFICATION` / `REVIEW`), `ExecutionStep.origin`, crescimento dinâmico de `Task.progress.totalSteps`, revisões por tarefa (`GET/POST /tasks/{id}/reviews`, `GET /tasks/{id}/reviews/{number}`), `POST /tasks/{id}/debug`, análises iniciadas pelo servidor, 7 agentes completos e eventos `review.finished`, `analysis.state_changed`, `memory.note_changed` e `memory.status_changed`. | **Compatibilidade completa implementada e testada por contrato/integração** (`TaskApprovals.test.tsx`, `ReviewsPage.test.tsx`, `openapiContract.test.ts`, `live-backend.spec.ts`), preservando retrocompatibilidade graciosa quando `/executions` responde `404`. |
| `docs/api/api-conventions.md` | **Publicado** | Erros RFC 9457 (`code`, `traceId`, `errors[]`) com tratamento dedicado para `409` (`APPROVAL_OUTDATED`, `INVALID_STATE`, `MODEL_NOT_CHOSEN`, `WRITE_NOT_ALLOWED`, `RESUME_CONFLICT`, `TASK_ACTIVE`, `NOTE_EXISTS`, `NOTE_CONFLICT`, `NOTE_READ_ONLY`, `VAULT_NOT_CONNECTED`, `VAULT_UNAVAILABLE`, `REPOSITORY_UNAVAILABLE`) e `403 TOKEN_REQUIRED` (sem UI de administração de comandos). |
| `docs/api/frontend-integration.md` | **Publicado (`0.6.0-draft` em `main` / `0.7.0-draft` em `backend`)** | Regras de consentimento explícito (§6, §11), revisões por tarefa e limites de evidência (§12), eventos SSE (§5.1) e dados não confiáveis/sensíveis (diffs não persistidos nem registrados em log) aplicadas. |
| `contracts/engine-api/v1/openapi.yaml` | Contrato **interno** Java Backend ↔ Python Engine | **Nunca consumido pela GUI.** |

> **Itens adicionais de B7.2–B9 ainda pendentes para etapas futuras:** acionadores de `POST /tasks/{id}/execute`, `POST /tasks/{id}/replan` e `POST /tasks/{id}/debug` na UI; tela de leitura de `GET /projects/{id}/commands` (com instrução CLI, sem escrita pela GUI); disparo/acompanhamento de `POST /projects/{id}/analyses`; migração da tela `ExecutionsPage`/`ExecutionDetailPage` para `GET /tasks/{id}/executions` e `GET /executions/{id}/log`; `Models` e `Settings` REST (fase B8); e `docgen ui` (fase B9).

### Regras de conformidade e segurança (§1, §2, §6, §11, §12)

1. **Nenhum arquivo de contrato compartilhado nem módulo Java/Python foi alterado pelo Frontend.**
2. **Consentimento informado e fail-closed em aprovações (`approvalModel.ts` + `PendingApprovalPanel.tsx`):**
   - `PLAN` nunca é confundido com `OPERATION`; os botões, painéis e diálogos de confirmação distinguem explicitamente `PLAN`, `CHANGE_SET`, `DELETION`, `COMMAND` e `CORRECTION` (`VERIFICATION` vs. `REVIEW`).
   - Operações sempre carregam `GET /api/v1/tasks/{taskId}/operations/{number}` antes de habilitar qualquer decisão, com `gcTime: 0` e sem persistência/log de diffs (que podem conter segredos em texto puro, conforme §11).
   - Tipos de operação desconhecidos, falhas ao carregar detalhes, divergência de versão/número ou metadados obrigatórios ausentes **bloqueiam** decisões (fail-closed) sem jamais fabricar `kind: 'PLAN'` ou `version: 1`.
   - O diálogo captura um snapshot imutável do alvo revisado: se SSE ou refetch alterar a aprovação pendente enquanto o modal estiver aberto, a confirmação é bloqueada imediatamente.
   - Proteção síncrona contra submissões duplicadas e recarregamento automático em `409 APPROVAL_OUTDATED` / `INVALID_STATE`.
3. **Revisões por tarefa (`0.7.0-draft`, §12):**
   - Remoção definitiva das chamadas obsoletas `GET /api/v1/reviews` e `GET /api/v1/reviews/{reviewId}`.
   - Uso exclusivo de `GET /api/v1/tasks/{taskId}/reviews`, `GET /api/v1/tasks/{taskId}/reviews/{number}` e `POST /api/v1/tasks/{taskId}/reviews`.
   - Identidade composta `(taskId, number)` nas rotas (`/tasks/:taskId/reviews/:reviewNumber`), listas e chaves de cache (`['task-reviews', taskId, ...]` e `['task-review', taskId, reviewNumber, ...]`).
   - Distinção clara entre achados `DOCGEN` (regras determinísticas, informativos) e `MODEL` (texto não confiável; `path` nunca vira link sem verificação), entre `FAILED` ("Not reviewed", nunca "Approved") e `DONE`, e aviso explícito de que `APPROVED` não garante automaticamente validade para alterações posteriores no disco.
4. **Sessão e proxy local:** cookie `HttpOnly` via `POST /api/v1/session` em produção (B9) e leitura por requisição de `runtime/server.json` apenas no proxy Node de desenvolvimento (`gui/vite.config.ts`), sem exposição ao navegador ou a `gui/dist/`.

---

## 2. Modos de dados (`live` vs. `demo`)

| Modo | Configuração | Comportamento | Uso permitido |
|---|---|---|---|
| `live` (padrão em `npm run dev` e forçado em `PROD=true`) | `VITE_DOCGEN_DATA_MODE=live` (ou omitido) | Requisições HTTP reais contra `/api/v1/...` e SSE real. Erros nunca são substituídos por dados simulados. | Produção e desenvolvimento integrado ao `docgen serve` |
| `demo` (somente desenvolvimento) | `VITE_DOCGEN_DATA_MODE=demo` (`npm run dev:demo`) | Serve fixtures tipadas de `gui/src/services/mocks/demoFixtures.ts` com banner `DEMO MODE` visível. | Validação visual dos domínios pendentes (B8) ou sem backend local |

---

## 3. Eventos SSE (`0.7.0-draft` §5.1)

`KNOWN_REALTIME_EVENT_TYPES` e `handleRealtimeEvent` (`AppProviders.tsx`) cobrem todos os eventos oficiais do contrato `0.7.0-draft`:

| Evento SSE | Invalidação no TanStack Query |
|---|---|
| `stream.reset` | Recarrega todos os domínios ativos (`overview`, `tasks`, `task`, `task-activity`, `task-operations`, `task-operation`, `task-reviews`, `task-review`, `executions`, `execution`, `agents`, `architecture`, `memory*`, `documents`) |
| `task.created`, `task.state_changed`, `task.step_started`, `task.step_completed`, `task.progress`, `task.failed`, `task.completed` | Invalida `overview`, `tasks`, `executions`, `agents`, `task`, `task-activity`, `task-operations` e `task-operation` (e `task-reviews` ao concluir/falhar) |
| `agent.activity`, `tool.result` | Invalida `overview`, `executions`, `agents`, `task`, `task-activity`, `task-operations` |
| `review.finished` | Invalida `task-reviews` da tarefa e `task-review` específica para `(taskId, payload.review)` (além de `task`, `tasks`, `overview`, `agents`) |
| `memory.note_changed`, `memory.status_changed` | Invalida `memory`, `memory-entries`, `memory-entry`, `overview` |
| `analysis.state_changed` | Invalida `architecture`, `projects`, `overview` |
| `execution.log` | Entregue diretamente aos assinantes do stream sem refetch REST redundante |

---

## 4. Limitações conhecidas de endpoints ainda fora do contrato

- `GET /api/v1/documents` (Documentation), `GET /api/v1/models/providers` (Models) e `GET /api/v1/settings` (Settings) seguem como integrações preparadas aguardando publicação dos respectivos contratos nas próximas fases (B8).
- A página `ExecutionsPage` ainda consome a interface legada `/api/v1/executions` (não existe listagem global de execuções na `0.6.0-draft`, apenas `GET /api/v1/tasks/{taskId}/executions` + `GET /api/v1/executions/{executionId}` + `/log`); a migração completa dessa tela fica registrada para a próxima etapa de execução.
