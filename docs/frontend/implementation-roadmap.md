# DocGen — Roadmap Incremental do Frontend

| Campo | Valor |
|---|---|
| Documento | Plano incremental de implementação da GUI Web local |
| Branch | `feat/frontend-gui` |
| Relacionados | [Arquitetura do Frontend](architecture.md), [Design System](design-system.md), [Integração com API](api-integration.md) |

---

## 1. Estratégia de entrega

A construção do Frontend segue entregas incrementais pequenas, verificáveis e com fronteira explícita entre **integração real** e **modo de demonstração temporário**. Nenhuma etapa é considerada concluída apenas por compilar: cada uma exige tipagem estrita (`tsc --noEmit`), testes automatizados passando e revisão de acessibilidade/estados.

---

## 2. Etapas planejadas

### Etapa 0 — Diagnóstico e especificação técnica
- **Escopo:** inspeção do repositório, avaliação da UI legada (`docgen-desktop`), definição de arquitetura, design system, estratégia de integração com API/SSE e plano incremental.
- **Entregáveis:**
  - `docs/frontend/architecture.md`
  - `docs/frontend/design-system.md`
  - `docs/frontend/api-integration.md`
  - `docs/frontend/implementation-roadmap.md`
- **Critério de pronto:** documentos coerentes com o estado real do repositório e sem contratos inventados como definitivos.

### Etapa 1 — Fundação (`gui/`), Design System, App Shell, Camada HTTP/SSE e Overview
- **Escopo:**
  - Inicialização do projeto Vite + React + TypeScript + Tailwind CSS v4 + TanStack Query + React Router + Lucide Icons + Zod em `gui/`.
  - Implementação dos tokens de design (`styles/tokens.css`, `styles/index.css`) e primitivos base acessíveis (`Button`, `Badge`, `Panel`, `Skeleton`, `ConfirmDialog`, `TaskStateBadge`).
  - Implementação dos componentes de estado de interface (`LoadingState`, `EmptyState`, `ErrorState`, `BackendUnavailableState`, `DemoModeBanner`, `ConnectionStatus`).
  - `AppShell` completo com sidebar nos 4 grupos (`Workspace`, `Engineering`, `Knowledge`, `System`), seletor de projeto ativo, breadcrumbs, barra de status e suporte responsivo.
  - Camada centralizada `services/api/` (`HttpClient`, `ApiError`, registro `live`/`demo`), `services/events/` (`SseClient` com reconexão exponencial e deduplicação) e `services/mocks/` (explicitamente sinalizado em desenvolvimento).
  - Página **Overview** funcional consumindo a camada de serviços, com visualização de projeto atual, projetos registrados, tarefas recentes, execuções em andamento, estado dos 7 agentes, estado da memória (H2 + Obsidian), provedor de IA (Ollama) e atividades recentes.
  - Rotas estruturadas para as demais seções sinalizando claramente o estágio incremental (sem métricas falsas).
  - Suíte inicial de testes com Vitest + React Testing Library cobrindo `HttpClient`, `SseClient`, navegação, estados de UI e `Overview`.
- **Critério de pronto:** `typecheck`, `test` e `build` verdes em `gui/`.

### Etapa 2 — Projects, Tasks e Task Details
- **Escopo:**
  - **Projects:** lista de projetos, formulário validado com Zod para registro de projeto e página de contexto individual (`/projects/:projectId`) com stack identificada, estrutura, estado de análise, informações arquiteturais e histórico.
  - **Tasks:** lista filtrável por projeto, busca e pelos 11 estados oficiais (`CREATED` a `CANCELLED`), contadores reais e navegação rápida.
  - **Task Details (`/tasks/:taskId`):** objetivo, contexto, plano, critérios de aceitação, etapas, agentes envolvidos, arquivos afetados, resultados, problemas, aprovações, histórico e ações de aprovar/cancelar/retomar com diálogo de confirmação explícita.
- **Testes:** filtros, renderização dos 11 estados, fluxo de criação de projeto e confirmação de aprovação/cancelamento.

### Etapa 3 — Executions (SSE ao vivo) e Agents
- **Escopo:**
  - **Executions:** tabela e detalhe de execuções (ID, tarefa relacionada, agente, estado, início, duração, resultado, etapas e viewer de logs técnicos), com atualização em tempo real via `SseClient` (tratamento de reconexão e desconexão sem simulação artificial).
  - **Agents:** painel dos 7 agentes especializados (`Orchestrator`, `Planner`, `Executor`, `Reviewer`, `Debugger`, `Documenter`, `Memory Agent`) mostrando responsabilidade, disponibilidade, estado real, atividade atual, último resultado e histórico.
- **Testes:** reconexão/deduplicação SSE, atualização reativa da lista de execuções e validação de que agentes ociosos nunca são exibidos como ativos.

### Etapa 4 — Reviews, Architecture e Documentation
- **Escopo:**
  - **Reviews:** resumo, critérios avaliados, lista de problemas com hierarquia clara (`CRITICAL`, `WARNING`, `OBSERVATION`), arquivos relacionados, recomendações e veredito.
  - **Architecture:** visão estrutural de componentes, módulos, dependências, relacionamentos e tecnologias baseada estritamente em dados reais do projeto.
  - **Documentation:** listagem, busca, navegação, referências, data de atualização e renderizador `SafeMarkdown` (sem execução de scripts, sem carregamento de imagens externas, sem edição direta sem endpoint suportado).
- **Testes:** sanitização/bloqueio de conteúdo não confiável no `SafeMarkdown`, hierarquia de severidade e empty states para projetos sem análise.

### Etapa 5 — Memory (H2 + Obsidian), Models e Settings
- **Escopo:**
  - **Memory:** painel completo distinguindo explicitamente memória operacional (H2) e memória externa em Markdown (Obsidian — opcional), estado da conexão e caminho do vault, estado da indexação, fluxos de conectar/desconectar vault, categorias, memórias globais vs. por projeto, decisões técnicas, busca e leitura de notas (edição/exclusão condicionada a permissão explícita da API).
  - **Models:** gerenciamento de provedor local (`Ollama`) via Backend — disponibilidade, conexão, modelos disponíveis, modelo selecionado e configuração.
  - **Settings:** configurações categorizadas (Geral, Projetos, Memória, Modelos, Agentes, Interface, Sistema), sem armazenamento indevido de dados sensíveis no navegador.
- **Testes:** fluxo conectar/desconectar Obsidian, distinção visual H2 vs. Obsidian, indisponibilidade do Ollama sem travar demais telas.

### Etapa 6 — Alinhamento ao OpenAPI oficial e Testes E2E (Playwright)
- **Escopo:**
  - Alinhamento final de tipos, validadores Zod, endpoints REST e nomes de eventos SSE com `docs/api/openapi.yaml`, `docs/api/api-conventions.md` e `docs/api/frontend-integration.md`.
  - Remoção de qualquer fallback simulado em caminhos de produção.
  - Suíte Playwright cobrindo os fluxos ponta a ponta principais (navegação, aprovação de tarefa, acompanhamento de execução, gerenciamento de memória e tratamento de backend indisponível).
  - Verificação de acessibilidade (teclado, contraste, ARIA) e responsividade.

---

## 3. Matriz de acompanhamento (Integração vs. Simulação)

| Domínio | Etapa alvo | Estado atual | Origem de dados atual |
|---|---|---|---|
| Design System, Shell & Acessibilidade | Etapas 1 / 6 | Concluído | Local (UI), skip-link, Escape drawer, modais responsivos, validado em Playwright |
| Session Auth (`#code=...` + cookie `HttpOnly`) | Etapa 6 | Concluído | **Alinhado a `0.1.1-draft`** (`POST/DELETE /api/v1/session`, `SessionExpiredState` `docgen ui`) + proxy Vite `/api` |
| Overview & System Status | Etapas 1 / 6 | Concluído | **Alinhado a `0.1.1-draft`** (`GET /system/status` + `/system/version` + `/projects` + `/tasks` + `/agents`; `DISABLED` não é falha) / `demo` explícito em dev |
| Projects & Project Inspection | Etapas 2 / 6 | Concluído | **Alinhado a `0.1.1-draft`** (`ProjectPage`, `ProjectCreate { path, name }`, `ProjectInspection` com contagem de caminhos excluídos) / `demo` explícito em dev |
| Tasks, Approvals & Rejections | Etapas 2 / 6 | Concluído | **Alinhado a `0.1.1-draft`** (`TaskPage`, `state=`, `/plan`, `/transitions`, `ApprovalDecision`, `RejectionDecision`, `cancel` 202, `resume` 200) / `demo` explícito em dev |
| Executions & SSE | Etapas 3 / 6 | Concluído | SSE **alinhado a `0.1.1-draft`** (eventos nomeados + `stream.reset`, validado em E2E live); REST Executions aguardando fases B5–B8 / `demo` explícito em dev |
| Agents | Etapas 3 / 6 | Concluído | **Alinhado a `0.1.1-draft`** (`GET /api/v1/agents`, `IDLE`/`BUSY`, `capabilities`) / `demo` explícito em dev |
| Reviews | Etapa 4 | Concluído | Cliente `live` pronto sobre proposta REST (aguardando publicação no OpenAPI) / `demo` explícito em dev |
| Architecture | Etapa 4 | Concluído | Cliente `live` pronto sobre proposta REST (sem dados fabricados; aguardando fases B5–B8) / `demo` explícito em dev |
| Documentation | Etapa 4 | Concluído | `SafeMarkdown` (D-13, validado em Vitest + Playwright) + cliente `live` pronto sobre proposta REST / `demo` explícito em dev |
| Memory (H2 + Obsidian) | Etapa 5 | Concluído | H2 operacional + Obsidian opcional + `SafeMarkdown`; cliente `live` pronto sobre proposta REST (aguardando fases B5–B8) / `demo` explícito em dev |
| Models (Ollama via Backend) | Etapa 5 | Concluído | Provedor local exclusivamente via Backend; cliente `live` pronto sobre proposta REST (aguardando fases B5–B8) / `demo` explícito em dev |
| Settings | Etapa 5 | Concluído | 7 categorias, zero segredos no browser; cliente `live` pronto sobre proposta REST / `demo` explícito em dev |
| Suíte E2E (Playwright) & Contrato | Etapa 6 | Concluído | 45 testes Vitest/RTL (incl. contrato `0.1.1-draft` e sessão) + 9 testes Playwright E2E (demo + bundle `live` de produção) |
