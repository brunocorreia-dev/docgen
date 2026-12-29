import type { LocalePreference } from '@/preferences/uiPreferences';

export interface HelpGuide {
  id: string;
  category: 'start' | 'workflow' | 'knowledge' | 'security' | 'troubleshooting';
  title: Record<LocalePreference, string>;
  summary: Record<LocalePreference, string>;
  markdown: Record<LocalePreference, string>;
}

/**
 * Built-in offline engineering guides bundled with the DocGen Web GUI.
 * Rendered exclusively through SafeMarkdown (D-13) with zero external network calls.
 */
export const HELP_GUIDES: readonly HelpGuide[] = [
  {
    id: 'getting-started',
    category: 'start',
    title: {
      'pt-BR': 'Primeiros passos com o DocGen',
      'en-US': 'Getting Started with DocGen',
    },
    summary: {
      'pt-BR': 'Como iniciar o servidor local, abrir a sessão autenticada e começar sem atrito.',
      'en-US': 'How to start the local server, open an authenticated session, and begin smoothly.',
    },
    markdown: {
      'pt-BR': `# Primeiros passos com o DocGen

O **DocGen** é uma plataforma local-first de engenharia de software assistida por IA. O núcleo Java Spring Boot detém o estado oficial, a memória H2 e as políticas de segurança.

## Iniciando sua sessão local

Execute no terminal:

\`\`\`bash
docgen ui
\`\`\`

O comando inicia o servidor local em \`127.0.0.1\`, gera um **código de lançamento único** (válido por 60 segundos) e abre o navegador. A interface troca o código automaticamente por um cookie \`HttpOnly\`.

## O que funciona imediatamente sem IA

- Cadastro e inspeção de repositórios locais (\`File Guardian\`)
- Mapa arquitetural determinístico, módulos e dependências
- Busca lexical BM25 de trechos de código
- Memória persistente em H2 e integração opcional com Obsidian
- Diagnóstico local de ambiente`,
      'en-US': `# Getting Started with DocGen

**DocGen** is a local-first AI-assisted software engineering platform. The Java Spring Boot backend owns authoritative state, H2 operational memory, and security boundaries.

## Starting your local session

Run in your terminal:

\`\`\`bash
docgen ui
\`\`\`

This launches the loopback server on \`127.0.0.1\`, issues a **single-use launch code** (valid for 60 seconds), and opens your browser. The GUI exchanges it automatically for an \`HttpOnly\` session cookie.

## What works immediately without AI

- Local repository registration and File Guardian inspection
- Deterministic architecture map, modules, and dependency graph
- BM25 lexical code snippet search
- H2 operational memory and optional Obsidian vault sync
- Local environment diagnostics`,
    },
  },
  {
    id: 'registering-projects',
    category: 'start',
    title: {
      'pt-BR': 'Cadastro e contexto de projetos locais',
      'en-US': 'Registering Local Projects',
    },
    summary: {
      'pt-BR': 'Caminhos absolutos por sistema operacional, modo somente leitura por padrão e File Guardian.',
      'en-US': 'Cross-platform absolute paths, read-only default policy, and File Guardian.',
    },
    markdown: {
      'pt-BR': `# Cadastro de projetos locais

Navegadores web não podem navegar livremente pelo sistema de arquivos da máquina. Para registrar um projeto em **Projetos → Registrar Projeto**, informe o **caminho absoluto** do repositório:

- **Windows**: \`C:\\Users\\bruno\\projects\\meu-repo\`
- **Linux**: \`/home/bruno/projects/meu-repo\`
- **macOS**: \`/Users/bruno/projects/meu-repo\`

## Segurança por padrão

- A permissão de escrita no repositório começa **desabilitada** (\`repositoryWriteAllowed = false\`).
- O **File Guardian** verifica contenção canônica, symlinks e arquivos sensíveis (\`.env\`, chaves privadas, segredos) antes de qualquer leitura.`,
      'en-US': `# Registering Local Projects

Web browsers cannot browse arbitrary host directories natively. To register a repository in **Projects → Register Project**, paste its **absolute local path**:

- **Windows**: \`C:\\Users\\bruno\\projects\\my-repo\`
- **Linux**: \`/home/bruno/projects/my-repo\`
- **macOS**: \`/Users/bruno/projects/my-repo\`

## Safe by default

- Repository write permission starts **disabled** (\`repositoryWriteAllowed = false\`).
- **File Guardian** enforces canonical path containment, symlink checks, and sensitive-file redaction before any read.`,
    },
  },
  {
    id: 'tasks-lifecycle',
    category: 'workflow',
    title: {
      'pt-BR': 'Ciclo de vida das tarefas (11 estados oficiais)',
      'en-US': 'Task Lifecycle & 11 Official States',
    },
    summary: {
      'pt-BR': 'Entenda cada estado do Orchestrator, planejamento somente leitura, execução e recuperação.',
      'en-US': 'Understand each Orchestrator state, read-only planning, execution, and recovery.',
    },
    markdown: {
      'pt-BR': `# Ciclo de vida das tarefas

O backend Java controla estritamente os 11 estados oficiais:

1. \`CREATED\` — Tarefa registrada no banco H2.
2. \`ANALYZING\` — Coleta somente leitura de contexto do repositório.
3. \`PLANNING\` — O Planner elabora o plano versionado.
4. \`WAITING_APPROVAL\` — Pausada aguardando sua decisão explícita.
5. \`APPROVED\` — Plano aprovado; pronta para execução quando você iniciar.
6. \`EXECUTING\` — O Executor propõe operações (diffs, comandos, exclusões).
7. \`VALIDATING\` — Verificações determinísticas pós-execução.
8. \`REVIEWING\` — O Reviewer avalia alterações e gera achados.
9. \`COMPLETED\` — Concluída com sucesso.
10. \`FAILED\` — Interrompida ou falhou; suporta diagnóstico (\`Debug\`) ou replanejamento.
11. \`CANCELLED\` — Cancelada explicitamente pelo usuário.`,
      'en-US': `# Task Lifecycle

The Java backend enforces 11 official task states:

1. \`CREATED\` — Task recorded in H2.
2. \`ANALYZING\` — Read-only repository context collection.
3. \`PLANNING\` — Planner generates a versioned plan.
4. \`WAITING_APPROVAL\` — Paused awaiting your explicit decision.
5. \`APPROVED\` — Plan approved; ready for execution when you trigger it.
6. \`EXECUTING\` — Executor proposes operations (diffs, commands, deletions).
7. \`VALIDATING\` — Deterministic post-execution verification.
8. \`REVIEWING\` — Reviewer evaluates changes and reports findings.
9. \`COMPLETED\` — Finished successfully.
10. \`FAILED\` — Interrupted or failed; supports diagnosis (\`Debug\`) or replanning.
11. \`CANCELLED\` — Explicitly cancelled by the user.`,
    },
  },
  {
    id: 'human-approvals',
    category: 'workflow',
    title: {
      'pt-BR': 'Aprovação humana: Planos, Diffs, Comandos e Correções',
      'en-US': 'Human Approvals: Plans, Diffs, Commands & Corrections',
    },
    summary: {
      'pt-BR': 'Como funcionam os portões de consentimento e por que nunca há aprovação em lote.',
      'en-US': 'How consent gates work and why batch or silent approval is disabled by design.',
    },
    markdown: {
      'pt-BR': `# Central de Aprovações Humanas

Toda decisão crítica no DocGen é **individual, explícita e contextualizada**:

- **PLAN**: aprova a versão específica do plano antes de qualquer execução.
- **CHANGE_SET**: exibe todos os arquivos afetados e diffs verificados. Se um diff estiver incompleto ou divergente, a aprovação permanece bloqueada.
- **DELETION**: exclusões de arquivo são sempre separadas e exigem confirmação destrutiva dedicada.
- **COMMAND**: exibe a linha de comando somente leitura, tokens \`argv\` e limite de timeout definidos pelo backend.
- **CORRECTION**: adiciona uma etapa de correção após verificação ou revisão; alterações subsequentes continuam sujeitas às aprovações de operação.

A interface **nunca** oferece "aprovar tudo" nem aprovação automática por atalho de teclado.`,
      'en-US': `# Human Approvals Center

Every critical decision in DocGen is **individual, explicit, and contextualized**:

- **PLAN**: approves a specific plan version before execution starts.
- **CHANGE_SET**: displays all affected files and integrity-checked diffs. Incomplete or mismatched diffs fail closed and block approval.
- **DELETION**: file deletions are isolated and require dedicated destructive confirmation.
- **COMMAND**: displays the read-only command line, \`argv\` tokens, and backend-enforced timeout.
- **CORRECTION**: proposes an additional fix step after verification or review; subsequent edits remain subject to operation approvals.

The interface **never** offers "approve all" or keyboard-shortcut auto-approval.`,
    },
  },
  {
    id: 'diff-inspection',
    category: 'workflow',
    title: {
      'pt-BR': 'Inspeção segura de Diffs (Unificado e Lado a Lado)',
      'en-US': 'Safe Diff Inspection (Unified & Side-by-Side)',
    },
    summary: {
      'pt-BR': 'Alternância de visualização, numeração real de linhas e proteção D-13 contra conteúdo não confiável.',
      'en-US': 'Switching modes, real line numbers, and D-13 untrusted-text safeguards.',
    },
    markdown: {
      'pt-BR': `# Inspeção segura de Diffs

O visualizador de diffs nas telas de Aprovação e Histórico de Operações suporta:

- **Unificado** e **Lado a lado** (derivado estritamente dos cabeçalhos \`@@\`, sem fabricar linhas).
- **Numeração real** de linhas antigas e novas.
- **Navegação rápida por arquivo** e expansão/recolhimento individual ou global.
- **Segurança D-13**: todo texto de código é renderizado literalmente como texto puro escapado (nunca HTML) e nunca é gravado em \`localStorage\` ou logs do navegador.`,
      'en-US': `# Safe Diff Inspection

The diff viewer inside Pending Approvals and Operations History supports:

- **Unified** and **Side-by-side** views (derived strictly from \`@@\` hunk headers without fabricating lines).
- **Exact old/new line numbers**.
- **Quick file navigation** and per-file or global collapse/expand controls.
- **D-13 Security**: all code is rendered strictly as escaped plain text (never HTML) and is never persisted to browser storage or logs.`,
    },
  },
  {
    id: 'commands-policy',
    category: 'security',
    title: {
      'pt-BR': 'Política de comandos e comandos pré-aprovados',
      'en-US': 'Commands Policy & Pre-Approved Commands',
    },
    summary: {
      'pt-BR': 'Por que comandos autorizados são somente leitura na GUI e configurados apenas via CLI.',
      'en-US': 'Why authorized commands are read-only in the GUI and configured exclusively via CLI.',
    },
    markdown: {
      'pt-BR': `# Política de Comandos

A página de detalhes do projeto exibe a lista de comandos declarados (\`GET /api/v1/projects/{id}/commands\`) em modo **somente leitura**.

- Comandos marcados como pré-aprovados podem ser executados sem novo prompt individual durante a etapa de verificação.
- A alteração dessa política exige o token de CLI diretamente no terminal — a GUI nunca solicita nem armazena o token de CLI.`,
      'en-US': `# Commands Policy

The Project Detail page displays declared project commands (\`GET /api/v1/projects/{id}/commands\`) in **read-only** mode.

- Commands marked as pre-approved may run without an additional prompt during verification.
- Modifying command policies requires the CLI token directly in the terminal — the GUI never asks for or stores the CLI token.`,
    },
  },
  {
    id: 'reviews-debugging',
    category: 'workflow',
    title: {
      'pt-BR': 'Revisões técnicas e diagnóstico de falhas',
      'en-US': 'Technical Reviews & Failure Diagnosis',
    },
    summary: {
      'pt-BR': 'Diferença entre regras determinísticas DOCGEN e achados do modelo, veredito do backend e Debug.',
      'en-US': 'Distinguishing deterministic DOCGEN rules from model findings, backend verdicts, and Debug.',
    },
    markdown: {
      'pt-BR': `# Revisões Técnicas e Diagnóstico

Cada revisão é vinculada à tarefa e identificada por \`(taskId, number)\`:

- **DOCGEN**: verificações determinísticas do núcleo Java.
- **MODEL**: achados gerados pelo Reviewer local.
- **Veredito**: calculado exclusivamente pelo backend (\`APPROVED\` ou \`CHANGES_REQUESTED\`). Uma revisão com falha nunca é apresentada como aprovada.
- Use o botão **Agrupar por arquivo** para revisar achados organizados por caminho ou mantenha a ordem oficial de prioridade do backend.`,
      'en-US': `# Technical Reviews & Diagnosis

Each review is task-scoped and uniquely identified by \`(taskId, number)\`:

- **DOCGEN**: deterministic checks run by the Java core.
- **MODEL**: findings generated by the local Reviewer agent.
- **Verdict**: computed solely by the Backend (\`APPROVED\` or \`CHANGES_REQUESTED\`). Failed reviews are never shown as approved.
- Use **Group by file** to organize findings by file path, or keep authoritative Backend priority order.`,
    },
  },
  {
    id: 'architecture-code-search',
    category: 'knowledge',
    title: {
      'pt-BR': 'Mapa arquitetural, grafo de módulos e busca BM25',
      'en-US': 'Architecture Map, Dependency Graph & BM25 Search',
    },
    summary: {
      'pt-BR': 'Separação entre mapa determinístico (File Guardian) e análise por IA.',
      'en-US': 'Separating the deterministic File Guardian map from AI architectural analyses.',
    },
    markdown: {
      'pt-BR': `# Arquitetura e Busca de Código

A tela **Arquitetura** separa claramente duas camadas:

1. **Mapa Determinístico**: módulos, manifestos, linguagens, pontos de entrada, grafo interativo de dependências e busca BM25 de trechos — funciona mesmo sem Ollama.
2. **Análise Arquitetural por IA**: executada sob demanda quando um modelo local está disponível, sem substituir o mapa determinístico.

Clique em qualquer módulo no grafo ou na grade para filtrar suas dependências e relacionamentos verificados.`,
      'en-US': `# Architecture & Code Search

The **Architecture** view cleanly separates two layers:

1. **Deterministic Map**: modules, manifests, languages, entry points, interactive dependency graph, and BM25 snippet search — works even when Ollama is offline.
2. **AI Architectural Analysis**: triggered on demand when a local model is available, without replacing the deterministic map.

Click any module in the graph or component grid to highlight its verified edges and dependencies.`,
    },
  },
  {
    id: 'memory-obsidian',
    category: 'knowledge',
    title: {
      'pt-BR': 'Memória persistente (H2) e Obsidian opcional',
      'en-US': 'Persistent Memory (H2) & Optional Obsidian Vault',
    },
    summary: {
      'pt-BR': 'Como o DocGen armazena decisões localmente sem exigir Obsidian e como revisar propostas.',
      'en-US': 'How DocGen stores decisions locally without requiring Obsidian and how to review proposals.',
    },
    markdown: {
      'pt-BR': `# Memória Persistente e Obsidian

- **H2 Operacional**: embutido no backend local, sempre ativo para notas globais e por projeto.
- **Obsidian Vault (Opcional)**: você pode conectar um vault local para sincronizar notas em Markdown dentro de \`DocGen/\`. Notas fora dessa pasta são exibidas como somente leitura (\`NOTE_READ_ONLY\`).
- **Propostas de Agentes (\`PROPOSED\`)**: notas sugeridas por agentes só entram na memória ativa após sua aprovação explícita.`,
      'en-US': `# Persistent Memory & Obsidian

- **Operational H2**: embedded in the local backend, always active for global and project-scoped notes.
- **Obsidian Vault (Optional)**: optionally connect a local vault to sync Markdown notes inside \`DocGen/\`. Notes outside that managed folder are read-only (\`NOTE_READ_ONLY\`).
- **Agent Proposals (\`PROPOSED\`)**: agent-suggested notes enter active memory only after your explicit approval.`,
    },
  },
  {
    id: 'local-ai-ollama',
    category: 'knowledge',
    title: {
      'pt-BR': 'IA local com Ollama e modo sem IA',
      'en-US': 'Local AI with Ollama & Non-AI Mode',
    },
    summary: {
      'pt-BR': 'Mediação exclusiva via Backend, modelos locais e operação completa dos recursos determinísticos.',
      'en-US': 'Exclusive Backend mediation, local models, and deterministic features without AI.',
    },
    markdown: {
      'pt-BR': `# IA Local (Ollama)

A interface web **nunca** chama o Ollama diretamente. Toda inferência é mediada pelo Backend Java e pela Engine Python local.

Se o Ollama estiver desligado:
\`\`\`bash
ollama serve
ollama pull qwen2.5-coder:7b
\`\`\`

Mesmo sem Ollama ativo, você pode cadastrar projetos, inspecionar arquivos, explorar arquitetura determinística, buscar código, gerenciar memória H2/Obsidian e executar diagnósticos.`,
      'en-US': `# Local AI (Ollama)

The web GUI **never** connects directly to Ollama. All inference is mediated by the Java Backend and local Python Engine.

If Ollama is offline:
\`\`\`bash
ollama serve
ollama pull qwen2.5-coder:7b
\`\`\`

Even without Ollama running, you can register projects, inspect files, explore deterministic architecture, search code, manage H2/Obsidian memory, and run diagnostics.`,
    },
  },
  {
    id: 'cli-vs-gui',
    category: 'start',
    title: {
      'pt-BR': 'Relação entre CLI e Interface Web',
      'en-US': 'CLI-First Architecture vs. Web GUI',
    },
    summary: {
      'pt-BR': 'Mesmo estado oficial em tempo real via REST e SSE, sem lógica de negócio duplicada.',
      'en-US': 'Shared authoritative state via REST and SSE without duplicated business logic.',
    },
    markdown: {
      'pt-BR': `# CLI e Interface Web

O DocGen é **CLI-first**: ações feitas no terminal refletem na GUI via eventos **SSE** (\`/api/v1/events\`) e revalidação REST.

- Se um estado mudar pela CLI enquanto um diálogo de confirmação estiver aberto na GUI, o guarda de consistência invalida a confirmação obsoleta antes de enviar qualquer mutação.
- Operações administrativas sensíveis (como políticas de comandos permitidos) permanecem exclusivas da CLI.`,
      'en-US': `# CLI & Web Interface

DocGen is **CLI-first**: actions performed in the terminal reflect in the GUI via **SSE** (\`/api/v1/events\`) and REST revalidation.

- If state changes via CLI while a confirmation dialog is open in the GUI, the lifecycle guard invalidates the stale confirmation before sending any mutation.
- Privileged administrative policies (such as allowed command configuration) remain CLI-only.`,
    },
  },
  {
    id: 'security-privacy',
    category: 'security',
    title: {
      'pt-BR': 'Privacidade, sessões locais e armazenamento no navegador',
      'en-US': 'Privacy, Local Sessions & Browser Storage',
    },
    summary: {
      'pt-BR': 'Cookies HttpOnly, zero segredos no localStorage e exportação sanitizada de diagnósticos.',
      'en-US': 'HttpOnly cookies, zero secrets in localStorage, and sanitized diagnostic exports.',
    },
    markdown: {
      'pt-BR': `# Privacidade e Segurança

- **Sessão**: autenticada exclusivamente por cookie \`HttpOnly\` trocado a partir de código único.
- **Armazenamento do navegador**: a chave \`docgen.ui.preferences.v1\` guarda **apenas** preferências visuais (tema, idioma, densidade, sidebar, logs e IDs opacos de projetos fixados/recentes).
- **Nunca armazenados no navegador**: tokens, cookies, caminhos completos de repositório, código-fonte, diffs, prompts, logs ou conteúdo de notas.`,
      'en-US': `# Privacy & Security

- **Session**: authenticated exclusively via an \`HttpOnly\` cookie exchanged from a single-use launch code.
- **Browser storage**: \`docgen.ui.preferences.v1\` stores **only** visual preferences (theme, locale, density, sidebar, log toggles, and opaque pinned/recent project IDs).
- **Never stored in browser**: tokens, cookies, full repository paths, source code, diffs, prompts, logs, or note contents.`,
    },
  },
  {
    id: 'troubleshooting',
    category: 'troubleshooting',
    title: {
      'pt-BR': 'Solução de problemas e Diagnóstico de Ambiente',
      'en-US': 'Troubleshooting & Environment Diagnostics',
    },
    summary: {
      'pt-BR': 'Como recuperar sessão expirada, reconectar SSE, resolver conflitos 409 e exportar relatório sanitizado.',
      'en-US': 'Recovering expired sessions, reconnecting SSE, handling 409 conflicts, and exporting sanitized reports.',
    },
    markdown: {
      'pt-BR': `# Solução de Problemas

- **Sessão expirada (401)**: execute \`docgen ui\` no terminal para gerar um novo código de lançamento.
- **Backend indisponível**: verifique se \`docgen serve\` está ativo em \`127.0.0.1\`.
- **Conflito (409 APPROVAL_OUTDATED / NOTE_CONFLICT)**: recarregue os detalhes mais recentes antes de confirmar novamente.
- **Diagnóstico**: acesse **/diagnostics** para verificar cada componente e exportar um resumo Markdown/JSON totalmente sanitizado.`,
      'en-US': `# Troubleshooting

- **Expired session (401)**: run \`docgen ui\` in your terminal to issue a fresh launch code.
- **Backend unavailable**: ensure \`docgen serve\` is running on \`127.0.0.1\`.
- **Conflict (409 APPROVAL_OUTDATED / NOTE_CONFLICT)**: reload the latest state before retrying your decision.
- **Diagnostics**: open **/diagnostics** to inspect every component and export a fully sanitized Markdown/JSON summary.`,
    },
  },
  {
    id: 'keyboard-shortcuts',
    category: 'start',
    title: {
      'pt-BR': 'Atalhos de teclado e produtividade',
      'en-US': 'Keyboard Shortcuts & Productivity',
    },
    summary: {
      'pt-BR': 'Navegação rápida com Ctrl+K, recolhimento de sidebar e foco acessível.',
      'en-US': 'Fast navigation with Ctrl+K, sidebar toggle, and accessible focus flow.',
    },
    markdown: {
      'pt-BR': `# Atalhos de Teclado

| Atalho | Ação |
| --- | --- |
| \`Ctrl+K\` / \`Cmd+K\` | Abrir ou fechar a Paleta de Comandos |
| \`Ctrl+B\` / \`Cmd+B\` | Recolher ou expandir a barra lateral (desktop) |
| \`Esc\` | Fechar diálogos, paleta ou menu móvel |
| \`Tab\` / \`Shift+Tab\` | Navegar entre controles com foco visível |

Por segurança, nenhum atalho aprova operações, altera permissões de escrita ou exclui dados.`,
      'en-US': `# Keyboard Shortcuts

| Shortcut | Action |
| --- | --- |
| \`Ctrl+K\` / \`Cmd+K\` | Open or close the Command Palette |
| \`Ctrl+B\` / \`Cmd+B\` | Collapse or expand desktop sidebar |
| \`Esc\` | Close dialogs, palette, or mobile drawer |
| \`Tab\` / \`Shift+Tab\` | Navigate controls with visible focus rings |

For safety, no shortcut approves operations, enables write permissions, or deletes data.`,
    },
  },
];
