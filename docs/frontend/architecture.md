# DocGen — Arquitetura do Frontend

| Campo | Valor |
|---|---|
| Documento | Arquitetura do Frontend Web local (`gui/`) |
| Status | **Vigente para desenvolvimento** (branch `feat/frontend-gui`) |
| Relacionados | [Design System](design-system.md), [Integração com API](api-integration.md), [Roadmap de Implementação](implementation-roadmap.md), [Arquitetura Geral](../arquitetura/arquitetura-geral.md), [Padrões de Desenvolvimento](../desenvolvimento/padroes.md) |

---

## 1. Diagnóstico do repositório e avaliação de compatibilidade

A inspeção da base atual (`main`) identificou os seguintes módulos e características:

| Módulo / Diretório | Tecnologia atual | Papel atual | Compatibilidade com a nova GUI Web |
|---|---|---|---|
| `docgen-desktop/` | Java 21 + JavaFX (`javafx-controls`), Maven, MVVM leve | Interface desktop acoplada em processo ao `docgen-backend` | **Não reaproveitável em código.** Será substituída gradualmente pela GUI Web desacoplada via HTTP/SSE. |
| `docgen-backend/` | Java 21 + Spring Boot (`web-application-type=none`), H2 + Flyway | Autoridade de estado, persistência, acesso seguro a arquivos, operações e controle da engine | **Autoridade mantida.** Evoluirá (sob responsabilidade do Backend) para expor a API REST + SSE local documentada em `docs/api/openapi.yaml`. |
| `docgen-ai/` | Python 3.12+ + FastAPI + Pydantic | Engine de IA local e comunicação com Ollama | **Não acessada diretamente pelo Frontend.** Toda comunicação passa exclusivamente pelo Backend. |
| `contracts/engine-api/v1/` | OpenAPI 3.1 (v1.4, streaming NDJSON) | Contrato interno Java ↔ Python | **Contrato interno.** Não deve ser consumido diretamente pela GUI Web. |
| `docs/api/` | *Inexistente nesta revisão* | Contrato oficial Backend ↔ GUI (`openapi.yaml`, `api-conventions.md`, `frontend-integration.md`) | **Pendente.** Enquanto ausente, a GUI opera com camada de serviços desacoplada e modo de demonstração explícito. |
| `gui/` | *Inexistente nesta revisão* | Nova interface Web local (React + TypeScript + Vite) | **A criar** de forma isolada nesta branch. |

### 1.1. Ativos da interface legada (`docgen-desktop`) reaproveitáveis conceitualmente

Nenhum código JavaFX é portado diretamente para TypeScript/React, mas quatro decisões consolidadas no módulo legado são preservadas como invariantes na GUI Web:

1. **Renderização segura de Markdown (D-13 / `MarkdownView`):** conteúdo gerado por IA ou proveniente de repositórios locais é tratado como **não confiável**. O renderizador Web não executa HTML arbitrário nem scripts, bloqueia o carregamento automático de imagens externas (`http://` / `https://`) para evitar exfiltração via prompt injection e exibe destinos de links de forma transparente.
2. **Revisão e confirmação humana (P7 / ADR 0010):** nenhuma ação destrutiva, escrita em repositório ou aprovação/cancelamento de tarefa ocorre sem confirmação explícita do usuário.
3. **Degradação graciosa / Local-first (P1, P2):** indisponibilidade do provedor de IA (Ollama) ou da engine não bloqueia a consulta a projetos, tarefas, histórico ou memória; indisponibilidade do próprio Backend é tratada com estado explícito e ação de reconexão.
4. **Vocabulário de domínio e estados de erro:** códigos de erro de domínio já existentes (ex.: `PROVIDER_UNAVAILABLE`, `MODEL_NOT_FOUND`, `CANCELLED`, `TIMEOUT`) e estados de repositório (`AVAILABLE`, `MISSING`, `NOT_READABLE`) servem de referência semântica até a publicação do OpenAPI oficial.

---

## 2. Princípios arquiteturais da GUI

1. **Interface complementar à CLI:** a GUI representa visualmente o mesmo ambiente operacional do terminal. Não duplica regras de negócio, não cria estados incompatíveis com o Backend e não exige seu uso para operar o DocGen.
2. **Local-first estrito:** executa integralmente em ambiente local (`127.0.0.1` / `localhost`). Nenhuma chamada a CDNs externos, fontes remotas obrigatórias, telemetria ou analytics de terceiros.
3. **Backend como única fonte de verdade:** o Frontend nunca acessa H2, sistema de arquivos do repositório, Vault do Obsidian diretamente nem a API do Ollama (`127.0.0.1:11434`). Toda leitura e mutação passa pela camada de serviços HTTP/SSE voltada ao Backend.
4. **Separação explícita entre dados reais e modo de demonstração:** enquanto o contrato `docs/api/openapi.yaml` ou um endpoint específico não existir, dados simulados ficam isolados em `src/services/mocks/`, ativados explicitamente via configuração de ambiente (`VITE_DOCGEN_DATA_MODE=demo`), sempre sinalizados na interface com indicador visual inequívoco e desabilitados por padrão em builds de produção.
5. **Segurança no navegador:** nenhum segredo ou credencial sensível é persistido em `localStorage` ou `sessionStorage`. Preferências locais se restringem a estado de UI não sensível (ex.: sidebar recolhida, projeto selecionado na sessão, filtros ativos).

---

## 3. Stack tecnológica

| Camada | Tecnologia | Papel |
|---|---|---|
| Runtime / Build | Vite + TypeScript (strict) | Empacotamento rápido, HMR local e verificação estática rigorosa |
| UI | React 19 | Composição declarativa de interfaces |
| Estilização | Tailwind CSS v4 + CSS custom properties | Tokens de design centralizados e utilitários enxutos |
| Primitivos acessíveis | Componentes estilo shadcn/ui + Radix UI (sob demanda) | Acessibilidade (ARIA, teclado, foco) sem lock-in visual |
| Ícones | `lucide-react` | Iconografia técnica consistente e leve |
| Roteamento | `react-router-dom` | Navegação declarativa, rotas aninhadas e breadcrumbs |
| Estado remoto e cache | `@tanstack/react-query` | Queries, invalidação dirigida por SSE, retry controlado e estados de rede |
| Validação de borda | `zod` | Validação de payloads da API, eventos SSE e formulários |
| Testes unitários/componentes | Vitest + React Testing Library + `@testing-library/user-event` | Testes rápidos de componentes, hooks, cliente HTTP e SSE |
| Testes E2E | Playwright (etapa dedicada) | Verificação ponta a ponta dos fluxos críticos no navegador |

Dependências são mantidas enxutas. Bibliotecas de gráficos ou diagramas só entram quando houver dados reais de arquitetura/métricas fornecidos pelo Backend.

---

## 4. Estrutura de diretórios (`gui/`)

```text
gui/
├── public/                     # Ativos estáticos locais (favicon SVG, etc.)
├── src/
│   ├── app/
│   │   ├── layout/             # AppShell, Sidebar, TopBar, Breadcrumbs, StatusBar, DemoBanner
│   │   ├── providers/          # QueryProvider, WorkspaceContext, RealtimeProvider
│   │   └── router/             # Definição de rotas e metadados de navegação
│   ├── components/
│   │   ├── ui/                 # Primitivos do Design System (Button, Badge, Card, Dialog, Tabs, etc.)
│   │   ├── shared/             # StatusBadge, TaskStateBadge, SafeMarkdown, CodeBlock, KeyValueList
│   │   └── feedback/           # LoadingState, EmptyState, ErrorState, BackendUnavailableState, ConnectionBadge
│   ├── features/
│   │   ├── overview/           # Visão operacional do ambiente
│   │   ├── projects/           # Listagem, registro e contexto individual de projetos
│   │   ├── tasks/              # Lista de tarefas, filtros, detalhes, plano e aprovação
│   │   ├── executions/         # Acompanhamento de execuções, logs e stream SSE
│   │   ├── agents/             # Estado real e atividade dos 7 agentes especializados
│   │   ├── reviews/            # Resultados de revisão com hierarquia de severidade
│   │   ├── architecture/       # Visualização estrutural de componentes e dependências reais
│   │   ├── documentation/      # Consulta e leitura segura de documentação Markdown
│   │   ├── memory/             # Memória operacional (H2) vs. conhecimento externo (Obsidian)
│   │   ├── models/             # Provedores de IA locais (Ollama) gerenciados via Backend
│   │   └── settings/           # Configurações categorizadas (sem persistir segredos no browser)
│   ├── services/
│   │   ├── api/                # HttpClient, ApiError, configuração de Base URL, módulos por domínio
│   │   ├── events/             # SseClient, reconexão exponencial, deduplicação e bridge para QueryClient
│   │   └── mocks/              # Fixtures tipadas e provedor de modo demonstração (dev-only explícito)
│   ├── hooks/                  # Hooks reutilizáveis (ex.: useActiveProject, useRealtimeStatus)
│   ├── types/                  # Contratos de domínio tipados (alinhados ao OpenAPI quando disponível)
│   ├── lib/                    # Utilitários puros (cn, formatação de duração/datas, sanitização)
│   └── styles/                 # tokens.css e index.css (tema dark-first e variáveis semânticas)
├── index.html
├── package.json
├── tsconfig.json
├── vite.config.ts
└── vitest.config.ts
```

### Regras de fronteira entre camadas

- `features/*` nunca chamam `fetch` ou `EventSource` diretamente; consomem hooks/serviços de `services/api/` e `services/events/`.
- `components/ui/*` são agnósticos ao domínio do DocGen; `components/shared/*` conhecem tipos de domínio (`TaskStatus`, `AgentRole`, `ReviewSeverity`).
- `services/mocks/*` nunca são importados diretamente por componentes de página; a seleção entre `api` e `demo` ocorre exclusivamente na fábrica de serviços (`services/api/registry.ts`).

---

## 5. Modelo de estado

| Categoria de estado | Mecanismo | Exemplos |
|---|---|---|
| Estado remoto (servidor) | TanStack Query | Projetos, tarefas, detalhes de tarefa, execuções, agentes, revisões, memória, modelos, saúde do backend |
| Atualizações em tempo real | `SseClient` → atualização/invalidação no `QueryClient` | `task.created`, `task.updated`, `execution.started`, `execution.progress`, `agent.activity`, `step.completed`, `review.completed`, `execution.failed`, `execution.completed` |
| Estado global de sessão da UI | React Context (`WorkspaceContext`) | Projeto ativo selecionado, modo de dados (`live` vs. `demo`), estado da conexão SSE |
| Estado local de componente | `useState` / `useReducer` | Filtros de tabela, texto de busca, abas selecionadas, abertura de diálogos de confirmação |
| Estado de URL | React Router (`params` e `searchParams`) | `/projects/:projectId`, `/tasks/:taskId`, `/tasks?status=WAITING_APPROVAL` |

---

## 6. Matriz obrigatória de estados da interface

Toda tela e painel de dados deve tratar explicitamente:

| Estado | Componente / Comportamento padrão |
|---|---|
| **Loading** | Skeletons estruturais discretos (sem spinners exagerados) com `aria-busy="true"` |
| **Empty** | `EmptyState` explicando o motivo e a ação cabível (inclusive menção ao comando CLI equivalente quando aplicável) |
| **Error** | `ErrorState` com código/mensagem amigável (sem stack traces brutos) e botão de nova tentativa |
| **Success** | Conteúdo principal estruturado com carimbo de atualização quando relevante |
| **Offline (navegador)** | Detecção via `navigator.onLine` + banner discreto informando perda de conectividade local |
| **Backend unavailable** | `BackendUnavailableState` diferenciando falha de rede (`ECONNREFUSED` / timeout) de erro 5xx, com instruções de verificação do daemon local e retry |
| **Permission denied** | Mensagem clara indicando operação não autorizada pelo Backend (ex.: escrita em repositório bloqueada ou operação de memória somente leitura) |
| **Partial data** | Indicação inline por bloco quando um subsistema (ex.: Ollama ou Obsidian) está indisponível enquanto o restante do ambiente responde normalmente |
| **Reconnecting** | Indicador `Reconnecting` na barra de status/header enquanto o `SseClient` executa backoff exponencial |

---

## 7. Navegação e orientação espacial

A estrutura de navegação lateral organiza os domínios em quatro grupos fixos:

- **Workspace:** Overview (`/overview`), Projects (`/projects`, `/projects/:projectId`)
- **Engineering:** Tasks (`/tasks`, `/tasks/:taskId`), Executions (`/executions`), Agents (`/agents`), Reviews (`/reviews`)
- **Knowledge:** Architecture (`/architecture`), Documentation (`/documentation`), Memory (`/memory`)
- **System:** Models (`/models`), Settings (`/settings`)

Complementos obrigatórios de orientação:
- **Seletor de projeto atual** sempre visível no topo da sidebar/header, filtrando ou contextualizando o ambiente sem esconder a visão global.
- **Breadcrumbs** em todas as rotas de detalhe e subseções (ex.: `Engineering / Tasks / TSK-042`).
- **Barra de status inferior** minimalista exibindo estado do Backend, estado do stream SSE, provedor de IA (Ollama) e modo de dados (`LIVE` ou `DEMO`).

---

## 8. Estratégia de testes

1. **Unitários (Vitest):** `HttpClient` (timeouts, mapeamento de erros, cancelamento), `SseClient` (parsing, reconexão, deduplicação por `eventId`), validadores Zod e formatadores.
2. **Componentes e integração de UI (Vitest + React Testing Library):** navegação por teclado, alternância de projeto ativo, renderização de todos os 11 estados de tarefa, estados de Loading / Empty / Error / BackendUnavailable / Demo, fluxos de confirmação de aprovação/cancelamento.
3. **Contrato (Vitest + Zod):** assim que `docs/api/openapi.yaml` for publicado, schemas Zod validam os payloads reais e fixtures contra o contrato oficial.
4. **Ponta a ponta (Playwright):** fluxos críticos (Overview → Projects → Task Details com aprovação → Executions → Memory) executados contra servidor local controlado na etapa de integração.
