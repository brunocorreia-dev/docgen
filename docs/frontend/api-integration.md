# DocGen — Integração com a API do Backend

| Campo | Valor |
|---|---|
| Documento | Camada de comunicação HTTP/SSE e mapeamento de contratos |
| Status | **Aguardando publicação de `docs/api/openapi.yaml`** |
| Relacionados | [Arquitetura do Frontend](architecture.md), [Design System](design-system.md), [Roadmap](implementation-roadmap.md) |

---

## 1. Situação atual dos contratos no repositório

A inspeção da branch `main` e da branch paralela de Backend (`feat/backend-core`, somente leitura) identificou:

| Arquivo de contrato esperado | Status em `main` | Status em `feat/backend-core` | Ação no Frontend |
|---|---|---|---|
| `docs/api/openapi.yaml` | Ausente | **Rascunho `0.1.0-draft`** (System, Projects, Tasks, Agents, Events; `x-status: draft`) | Alinhamento progressivo iniciado: `HttpClient` suporta RFC 9457 Problem Details, `SseClient` suporta eventos SSE nomeados e `stream.reset`, e `GET /api/v1/agents` adapta o schema `0.1.0-draft` (`IDLE`/`BUSY`, `capabilities`, `currentTaskId`). |
| `docs/api/api-conventions.md` | Ausente | **Rascunho `0.1.0-draft`** | Adotadas regras de erro RFC 9457 (`code` + `traceId` + `errors[]`), extensibilidade de `EventType` e ignorar campos desconhecidos. |
| `docs/api/frontend-integration.md` | Ausente | **Rascunho `0.1.0-draft`** | Fluxo de sessão por cookie `HttpOnly` (`credentials: 'same-origin'`), `stream.reset` e texto não confiável tratados. |
| `contracts/engine-api/v1/openapi.yaml` | Presente (v1.4) | Presente (v1.4) | Contrato **interno** Java Backend ↔ Python Engine. **Nunca consumido pela GUI.** |

> **Observação do rascunho `0.1.0-draft`:** o próprio `frontend-integration.md` do Backend registra que o servidor (`docgen serve`/`docgen ui`) entra na fase B4 e que **Memory, Architecture, Executions e Models** entram nas fases B5 a B8. Portanto, `Executions` permanece com proposta de endpoints aguardando publicação oficial.

### Regras de conformidade adotadas pelo Frontend

1. **Nenhum arquivo de contrato compartilhado foi alterado unilateralmente.** O Frontend não toca em `docs/api/` da branch de Backend.
2. **Nenhuma chamada direta ao Ollama ou à engine Python.** A GUI se comunica exclusivamente com a Base URL configurada para o Backend (`VITE_DOCGEN_API_BASE_URL`, padrão `http://127.0.0.1:8080`).
3. **Sem acesso a banco de dados ou filesystem local.** Operações de projetos, memória (H2 / Obsidian), documentação e aprovações dependem 100% de endpoints autorizados no Backend.

---

## 2. Modos de dados (`live` vs. `demo`)

Para permitir desenvolvimento e validação visual sem apresentar dados fictícios como reais, a camada `gui/src/services/api/` suporta dois modos explícitos:

| Modo | Configuração | Comportamento | Uso permitido |
|---|---|---|---|
| `live` (padrão em build de produção) | `VITE_DOCGEN_DATA_MODE=live` | Executa requisições HTTP reais contra `VITE_DOCGEN_API_BASE_URL` e abre stream SSE real. Se o Backend não responder, exibe `BackendUnavailableState`. | Produção e integração com Backend |
| `demo` (somente desenvolvimento) | `VITE_DOCGEN_DATA_MODE=demo` | Serve fixtures tipadas de `gui/src/services/mocks/`. Exibe obrigatoriamente o banner persistente `DEMO MODE` no topo e o selo `DEMO` na barra de status. | Desenvolvimento local antes da disponibilidade do endpoint |

> **Regra de segurança de build:** em `import.meta.env.PROD`, o modo padrão é sempre `live`. Fixtures de demonstração nunca silenciam falhas de conectividade em produção.

---

## 3. Arquitetura da camada de comunicação (`gui/src/services/`)

### 3.1. Cliente HTTP centralizado (`services/api/httpClient.ts`)

- Base URL configurável via `VITE_DOCGEN_API_BASE_URL` (padrão loopback local; aceita proxy Vite `/api` em desenvolvimento para evitar problemas de CORS local).
- Timeout configurável por requisição via `AbortController` (padrão `15s`).
- Suporte a cancelamento integrado ao `AbortSignal` do TanStack Query.
- Normalização de erros em `ApiError` com categorias tipadas:
  - `BACKEND_UNAVAILABLE` (erro de rede / conexão recusada / timeout)
  - `UNAUTHORIZED` (`401`) / `PERMISSION_DENIED` (`403`)
  - `NOT_FOUND` (`404`)
  - `CONFLICT` (`409`)
  - `VALIDATION_ERROR` (`400` / `422`)
  - `SERVER_ERROR` (`5xx`)
  - `CONTRACT_MISMATCH` (falha na validação Zod do payload recebido)
- Nenhum componente React importa `fetch` diretamente.

### 3.2. Validação de contrato com Zod

Cada resposta crítica passa por schema Zod antes de entrar no cache do TanStack Query. Em caso de divergência entre o payload do Backend e o schema esperado, o erro é classificado como `CONTRACT_MISMATCH` para diagnóstico imediato durante a integração.

### 3.3. Cliente SSE em tempo real (`services/events/sseClient.ts`)

Projetado para acompanhar o trabalho dos agentes sem recarregar a página:

- **Máquina de estados de conexão:** `idle` → `connecting` → `connected` → `reconnecting` → `disconnected` / `unavailable`.
- **Reconexão com backoff exponencial:** `1s`, `2s`, `4s`, `8s`, teto `30s` com jitter leve, resetando o contador ao estabilizar conexão.
- **Deduplicação de eventos:** janela limitada (ring buffer de IDs recentes) usando `Last-Event-ID` / `event.id` para evitar duplicações após reconexão.
- **Sem simulação enganosa:** em modo `demo`, o `SseClient` **não** gera atividade falsa periódica de agentes; permanece em estado explícito `demo_static` para respeitar a diretriz de não simular atividade em tempo real.
- **Integração com TanStack Query:** eventos recebidos invalidam ou atualizam de forma determinística as chaves de query afetadas (`tasks`, `executions`, `agents`, `reviews`, `overview`).

---

## 4. Eventos SSE esperados

Alinhados aos requisitos operacionais da plataforma (nomes finais sujeitos ao contrato `docs/api/openapi.yaml`):

| Evento lógico | Efeito esperado no cache da GUI |
|---|---|
| Task created | Invalida lista de tarefas e visão geral |
| Task updated | Atualiza tarefa específica em cache e invalida resumo do projeto |
| Execution started | Atualiza lista de execuções ativas e estado do agente associado |
| Execution progress | Acrescenta progresso/log incremental à execução ativa (deduplicado) |
| Agent activity | Atualiza atividade atual do agente sem sobrescrever histórico |
| Step completed | Atualiza etapas da tarefa e da execução relacionada |
| Review completed | Invalida revisões da tarefa/projeto e atualiza estado da tarefa |
| Execution failed | Marca execução com erro, atualiza tarefa e notifica na UI |
| Execution completed | Finaliza execução, atualiza resultado e invalida artefatos afetados |

---

## 5. Necessidades de API propostas ao responsável pelo Backend

> **Aviso:** os caminhos e formatos abaixo são **propostas de levantamento de requisitos** do Frontend, conforme Seção 14. Eles **não** constituem contrato definitivo e serão substituídos exatamente pelo que for definido em `docs/api/openapi.yaml`.

### 5.1. Sistema e saúde

| Necessidade | Caso de uso | Proposta de endpoint | Dados necessários |
|---|---|---|---|
| Saúde do ambiente | Status bar, `Overview`, detecção de `BackendUnavailable` | `GET /api/v1/health` | Status do backend, versão, estado da engine/Ollama, estado da memória (H2 e Obsidian), uptime |
| Stream de eventos | Atualizações em tempo real | `GET /api/v1/events` (`text/event-stream`) | `id`, `type`, `timestamp`, `projectId?`, `payload` cobrindo os 9 eventos da Seção 4 |

### 5.2. Projetos

| Necessidade | Caso de uso | Proposta de endpoint | Dados necessários |
|---|---|---|---|
| Listar projetos | Seletor de projeto, `Overview`, `Projects` | `GET /api/v1/projects` | `id`, `name`, `repositoryPath`, `repositoryStatus`, `analysisStatus`, `detectedStack[]`, `updatedAt` |
| Registrar projeto | Formulário de novo projeto | `POST /api/v1/projects` | Entrada: `name`, `repositoryPath`; Saída: projeto criado |
| Contexto do projeto | Página `/projects/:projectId` | `GET /api/v1/projects/{projectId}` | Metadados, stack identificada, estrutura resumida, informações arquiteturais, histórico recente |

### 5.3. Tarefas e aprovações

| Necessidade | Caso de uso | Proposta de endpoint | Dados necessários |
|---|---|---|---|
| Listar tarefas | `Overview` e `Tasks` com filtros | `GET /api/v1/tasks` (`?projectId=&status=&q=`) | `id`, `projectId`, `title`, `status` (11 estados exatos), `activeAgent?`, `createdAt`, `updatedAt` |
| Detalhes da tarefa | `/tasks/:taskId` | `GET /api/v1/tasks/{taskId}` | Objetivo, contexto, plano, critérios de aceitação, etapas, agentes envolvidos, arquivos afetados, resultados, problemas, aprovações, histórico |
| Aprovar / Cancelar / Retomar | Ações humanas com confirmação | `POST /api/v1/tasks/{taskId}/approve`, `.../cancel`, `.../resume` | Confirmação explícita, justificativa opcional; retorna tarefa atualizada |

### 5.4. Execuções, agentes e revisões

| Necessidade | Caso de uso | Proposta de endpoint | Dados necessários |
|---|---|---|---|
| Listar execuções e logs | `Executions` | `GET /api/v1/executions`, `GET /api/v1/executions/{executionId}` | `id`, `taskId`, `agent`, `status`, `startedAt`, `finishedAt`, `durationMs`, `steps[]`, `logs[]`, `result` |
| Estado dos agentes | `Overview` e `Agents` | `GET /api/v1/agents` | Os 7 agentes (`Orchestrator`, `Planner`, `Executor`, `Reviewer`, `Debugger`, `Documenter`, `Memory Agent`), responsabilidade, disponibilidade, estado real, atividade atual, último resultado e histórico |
| Revisões | `Reviews` e `Task Details` | `GET /api/v1/reviews` (`?projectId=&taskId=`) | Resumo, critérios avaliados, problemas com severidade (`CRITICAL`/`WARNING`/`OBSERVATION`), arquivos relacionados, recomendações, resultado final |

### 5.5. Conhecimento (Arquitetura, Documentação e Memória)

| Necessidade | Caso de uso | Proposta de endpoint | Dados necessários |
|---|---|---|---|
| Arquitetura do projeto | `Architecture` | `GET /api/v1/projects/{projectId}/architecture` | Componentes, módulos, dependências, relacionamentos, tecnologias, estrutura (somente dados reais analisados) |
| Documentação gerada | `Documentation` | `GET /api/v1/documents`, `GET /api/v1/documents/{docId}` | Lista, pesquisa, conteúdo Markdown, referências, projeto relacionado, data de atualização |
| Estado da memória e Obsidian | `Overview` e `Memory` | `GET /api/v1/memory/status`, `POST /api/v1/memory/obsidian/connect`, `POST /api/v1/memory/obsidian/disconnect` | Estado H2, estado conexão Obsidian (opcional), caminho do vault, estado da indexação, categorias |
| Consulta e busca de memória | `Memory` | `GET /api/v1/memory/entries` (`?scope=global|project&projectId=&source=h2|obsidian&q=`), `GET /api/v1/memory/entries/{id}` | Origem explícita (`H2` vs. `OBSIDIAN`), categoria, decisões técnicas, conteúdo da nota, histórico, permissões de edição/exclusão (`writable`) |

### 5.6. Modelos e Configurações

| Necessidade | Caso de uso | Proposta de endpoint | Dados necessários |
|---|---|---|---|
| Provedores e modelos | `Overview` e `Models` | `GET /api/v1/models/providers`, `PATCH /api/v1/models/selection` | Provedor (`ollama`), disponibilidade, conexão, modelos disponíveis, modelo selecionado, configuração |
| Configurações | `Settings` | `GET /api/v1/settings`, `PATCH /api/v1/settings` | Configurações agrupadas (Geral, Projetos, Memória, Modelos, Agentes, Interface, Sistema), sem retorno de segredos |

---

## 6. Plano de alinhamento quando `docs/api/openapi.yaml` for publicado

1. Comparar schemas de `docs/api/openapi.yaml` com `gui/src/types/` e `gui/src/services/api/`.
2. Substituir caminhos provisórios pelos endpoints oficiais sem alterar componentes de apresentação.
3. Atualizar validadores Zod e adicionar testes de contrato validando exemplos oficiais do OpenAPI.
4. Desativar mocks por domínio assim que cada endpoint real estiver operacional e validado.
