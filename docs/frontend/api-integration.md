# DocGen — Integração com a API do Backend

| Campo | Valor |
|---|---|
| Documento | Camada de comunicação HTTP/SSE e mapeamento de contratos |
| Status | **Compatível com `0.6.0-draft` (B7.2) e `0.7.0-draft` (B7.3, integrado em `main`) para aprovações de operações (`PLAN` / `CHANGE_SET` / `DELETION` / `COMMAND` / `CORRECTION`) e revisões por tarefa (`/tasks/{taskId}/reviews`)** |
| Relacionados | [Arquitetura do Frontend](architecture.md), [Design System](design-system.md), [Roadmap](implementation-roadmap.md) |

---

## 1. Situação atual dos contratos e matriz de verificação

O contrato oficial da API local publicado em `main` (`docs/api/openapi.yaml`) encontra-se na versão **`0.7.0-draft`** (fase B7.3 integrada). O cliente e a UI mantêm compatibilidade declarada com servidores **`0.6.0-draft`** (B7.2) e **`0.7.0-draft`** (B7.3):

| Arquivo / versão de contrato | Status no repositório | Cobertura no Frontend |
|---|---|---|
| `docs/api/openapi.yaml` (`0.6.0-draft`, B7.2) | **Versão anterior suportada** — Executions, Operations (`CHANGE_SET`, `DELETION`, `COMMAND` sem propriedade `correction`), `kind: OPERATION` em `approve`/`reject`, sem endpoint `/tasks/{id}/reviews`. | **Implementado e validado por testes de contrato e componentes:** `TaskOperationSchema` aceita ausência de `correction` (normalizando para `null`); telas de revisão exibem aviso explícito quando o servidor responde `404`/`405` em `/tasks/{id}/reviews` (sem fallback simulado). |
| `docs/api/openapi.yaml` (`0.7.0-draft`, B7.3 em `main`) | **Publicado em `main`** — acrescenta `Operation.kind: CORRECTION` (`VERIFICATION` / `REVIEW`), `ExecutionStep.origin`, crescimento dinâmico de `Task.progress.totalSteps`, revisões por tarefa (`GET/POST /tasks/{id}/reviews`, `GET /tasks/{id}/reviews/{number}`), 7 agentes completos e eventos SSE `review.finished`, `analysis.state_changed`, `memory.*`. | **Implementado, validado em testes unitários/componentes/contrato/E2E simulado e parcialmente validado contra backend Java B7.3 real** (detalhamento na tabela abaixo). |
| `docs/api/api-conventions.md` | **Publicado** | Erros RFC 9457 (`code`, `traceId`, `errors[]`) com tratamento dedicado para `409` (`APPROVAL_OUTDATED`, `INVALID_STATE`, `MODEL_NOT_CHOSEN`, `WRITE_NOT_ALLOWED`, `RESUME_CONFLICT`, `TASK_ACTIVE`, `NOTE_EXISTS`, `NOTE_CONFLICT`, `NOTE_READ_ONLY`, `VAULT_NOT_CONNECTED`, `VAULT_UNAVAILABLE`, `REPOSITORY_UNAVAILABLE`) e `403 TOKEN_REQUIRED` (sem UI de administração de comandos). |
| `docs/api/frontend-integration.md` | **Publicado (`0.7.0-draft`)** | Regras de consentimento explícito (§6, §11), revisões por tarefa e limites de evidência (§12), eventos SSE (§5.1) e dados não confiáveis/sensíveis (diffs não persistidos nem registrados em log) aplicadas. |
| `contracts/engine-api/v1/openapi.yaml` | Contrato **interno** Java Backend ↔ Python Engine | **Nunca consumido pela GUI.** |

### Separação transparente dos níveis de validação

| Capacidade | Implementada | Testes de contrato (`openapiContract`) | Unitários / Componentes / E2E HTTP simulado | Backend Java B7.3 real (`0.7.0-draft`) | Pendente de validação real |
|---|---|---|---|---|---|
| `Overview`, `SystemStatus`, `SystemVersion` (`0.7.0-draft`) | Sim | Sim | Sim | **Validado ao vivo** (repositório descartável) | — |
| `Agents` (7 agentes / 10 capacidades B7.3) | Sim | Sim | Sim | **Validado ao vivo** (`GET /api/v1/agents` → 7 agentes) | — |
| `Projects` (CRUD + File Guardian inspection) | Sim | Sim | Sim | **Validado ao vivo** | — |
| `Tasks` (criação, detalhes, transições, execuções, atividade) | Sim | Sim | Sim | **Validado ao vivo** (`CREATED` + consultas) | Transições executadas por LLM |
| Aprovações `PLAN`, `CHANGE_SET`, `DELETION`, `COMMAND`, `CORRECTION` | Sim | Sim (`0.6.0` e `0.7.0`) | Sim (unitários + componentes + E2E simulado) | Pendente (requer Ollama ativo para gerar planos/operações reais) | Fluxo completo com Ollama + servidor `0.6.0-draft` real |
| Revisões por tarefa (`GET/POST /tasks/{id}/reviews`, `/{number}`) | Sim | Sim (`0.7.0` + `404` em `0.6.0`) | Sim (componentes + E2E simulado) | **Parcialmente validado ao vivo** (`GET /tasks/{id}/reviews` → `200 []` em `TaskDetailPage` e `ReviewsPage`) | Revisão gerada pelo agente `Reviewer` com achados reais + `POST /reviews` com Ollama |

> **Itens adicionais de B7.2–B9 ainda pendentes para etapas futuras:** acionadores de `POST /tasks/{id}/execute`, `POST /tasks/{id}/replan` e `POST /tasks/{id}/debug` na UI; tela de leitura de `GET /projects/{id}/commands` (com instrução CLI, sem escrita pela GUI); disparo/acompanhamento de `POST /projects/{id}/analyses`; migração da tela `ExecutionsPage`/`ExecutionDetailPage` para `GET /tasks/{id}/executions` e `GET /executions/{id}/log`; `Models` e `Settings` REST (fase B8); e `docgen ui` (fase B9).

### Regras de conformidade e segurança (§1, §2, §6, §11, §12)

1. **Nenhum arquivo de contrato compartilhado nem módulo Java/Python foi alterado pelo Frontend.**
2. **Consentimento informado e fail-closed em aprovações (`approvalModel.ts` + `PendingApprovalPanel.tsx`):**
   - `PLAN` nunca é confundido com `OPERATION`; os botões, painéis e diálogos de confirmação distinguem explicitamente `PLAN`, `CHANGE_SET`, `DELETION`, `COMMAND` e `CORRECTION` (`VERIFICATION` vs. `REVIEW`).
   - Operações sempre carregam `GET /api/v1/tasks/{taskId}/operations/{number}` antes de habilitar qualquer decisão, com `gcTime: 0` e sem persistência/log de diffs (que podem conter segredos em texto puro, conforme §11).
   - **Integridade estrita de arquivos e diffs (`validateFileOperationIntegrity`):** `CHANGE_SET` aceita somente ações `CREATE`/`MODIFY` e `DELETION` aceita somente `DELETE`; `diffs[]` deve existir e corresponder 1-para-1 a `files[]` na mesma ordem e com o mesmo `path`. Conteúdo textual vazio ou composto apenas por espaços é permitido exclusivamente quando `added === 0 && removed === 0` (criação ou exclusão legítima de arquivo vazio); qualquer contador positivo exige conteúdo textual não vazio de diff unificado (sem confundir `outputCut` — exclusivo de saída de `COMMAND` — com truncamento de diff). Qualquer inconsistência bloqueia decisões (`INCONSISTENT_OPERATION`) e oferece recarga segura (`Reload Operation Details`).
   - **Vínculo integral de identidade na confirmação (`ApprovalTarget` + `isApprovalTargetStale`):** o diálogo captura `taskId`, `baseUrl`, `dataMode`, `version` e (para operações) `operationId`, `executionId`, `operationKind` e um digest em memória não reversível do conteúdo autorizado. Troca de rota, tarefa, execução, operação, workspace, falha de consulta ou corrupção dos detalhes invalida imediatamente a confirmação e impede o envio de qualquer decisão. A requisição HTTP usa explicitamente o `taskId` capturado no alvo revisado.
   - **Comunicação precisa de comandos pré-aprovados:** painéis e diálogos de `PLAN` e `CORRECTION` informam que alterações/exclusões de arquivos exigem aprovação individual e que comandos declarados seguem a política de autorização configurada pelo usuário, incluindo eventuais pré-aprovações existentes.
   - Tipos de operação desconhecidos, falhas ao carregar detalhes, divergência de versão/número ou metadados obrigatórios ausentes **bloqueiam** decisões (fail-closed) sem jamais fabricar `kind: 'PLAN'` ou `version: 1`.
   - Proteção síncrona contra submissões duplicadas e recarregamento automático em `409 APPROVAL_OUTDATED` / `INVALID_STATE`.
3. **Revisões por tarefa (`0.7.0-draft`, §12):**
   - Remoção definitiva das chamadas obsoletas `GET /api/v1/reviews` e `GET /api/v1/reviews/{reviewId}`.
   - Uso exclusivo de `GET /api/v1/tasks/{taskId}/reviews`, `GET /api/v1/tasks/{taskId}/reviews/{number}` e `POST /api/v1/tasks/{taskId}/reviews`.
   - Em servidores `0.6.0-draft` (onde `/tasks/{id}/reviews` retorna `404`), as telas informam explicitamente que revisões exigem API `0.7.0-draft`, sem recorrer a dados simulados.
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
