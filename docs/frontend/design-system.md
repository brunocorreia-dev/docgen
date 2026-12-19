# DocGen — Design System

| Campo | Valor |
|---|---|
| Documento | Sistema de Design da GUI Web local |
| Status | **Vigente para desenvolvimento** (branch `feat/frontend-gui`) |
| Relacionados | [Arquitetura do Frontend](architecture.md), [Integração com API](api-integration.md) |

---

## 1. Direção visual e identidade

O DocGen é um ambiente local de engenharia assistida por IA. Sua identidade visual prioriza legibilidade prolongada, densidade informacional controlada e precisão técnica — inspirada em consoles de engenharia, IDEs modernos e ferramentas de observabilidade, **sem copiar integralmente nenhum produto existente**.

### Princípios visuais

- **Dark-first com contraste técnico calibrado:** fundo carvão-ardósia neutro (evitando preto absoluto `#000000` para reduzir fadiga ocular em texto claro) com elevação estruturada por bordas finas (`1px`) e leves degraus de luminosidade, não por sombras pesadas.
- **Acento contido:** um único tom de acento primário (azul-aço técnico `#4C82F7` / `#3B71E8`) reservado para ação primária, item ativo e foco de teclado.
- **Cor exclusivamente semântica:** verde, âmbar, vermelho e ciano só aparecem para indicar estado operacional real (ex.: concluído, aguardando aprovação, falha, em execução). Nunca para decoração.
- **Tipografia funcional:** sans-serif neutra para interface e documentação; monoespaçada com números tabulares (`tabular-nums`) para IDs, caminhos de arquivo, logs, timestamps, durações, modelos e estados de contrato.
- **Densidade equilibrada:** layout de precisão (sidebar `240px`, header `48px`, status bar `28px`, paddings em múltiplos de `4px`), permitindo leitura rápida sem caixas aninhadas desnecessárias.

### O que é explicitamente proibido

- Gradientes decorativos em fundos, títulos ou cards.
- Sombras difusas excessivas ou efeitos de glassmorphism sem função.
- Cards aninhados desnecessariamente onde listas tabulares ou separadores `1px` comunicam melhor.
- Animações contínuas ou chamativas (exceto indicador discreto de execução ativa real, respeitando `prefers-reduced-motion`).
- Métricas "de vitrine" ou gráficos decorativos sem dado real do Backend.
- Estética de landing page ou marketing.

---

## 2. Tokens de design

Todos os tokens são definidos como CSS Custom Properties em `gui/src/styles/tokens.css` e expostos ao Tailwind CSS.

### 2.1. Cores de superfície e estrutura (Dark-first)

| Token | Valor Hex | Uso |
|---|---|---|
| `--dg-bg-canvas` | `#0B0E14` | Fundo base da aplicação |
| `--dg-bg-sidebar` | `#0F131B` | Navegação lateral e barra de status |
| `--dg-bg-surface` | `#131822` | Painéis, tabelas, headers e áreas de conteúdo |
| `--dg-bg-elevated` | `#19202D` | Modais, popovers, dropdowns e linha selecionada |
| `--dg-bg-subtle` | `#1E2636` | Hover de itens interativos, badges neutros, blocos de código |
| `--dg-border-subtle` | `#1F2735` | Divisórias internas e linhas de tabela |
| `--dg-border-default` | `#2B3548` | Bordas de painéis, inputs e botões secundários |
| `--dg-border-strong` | `#3B4861` | Bordas em hover e separação de foco estrutural |

### 2.2. Cores de texto

| Token | Valor Hex | Contraste sobre `#131822` | Uso |
|---|---|---|---|
| `--dg-text-primary` | `#E6ECF5` | ~14.5:1 (AAA) | Títulos, valores principais, texto primário |
| `--dg-text-secondary` | `#9AA6BA` | ~7.1:1 (AAA) | Rótulos, descrições, metadados secundários |
| `--dg-text-muted` | `#6D7A90` | ~4.6:1 (AA) | Placeholders, timestamps auxiliares, cabeçalhos de seção |
| `--dg-text-inverse` | `#0B0E14` | — | Texto sobre fundos de destaque claros |

### 2.3. Acento e cores semânticas

| Token | Valor Hex | Fundo sutil (`bg`) | Borda sutil (`border`) | Uso semântico |
|---|---|---|---|---|
| `--dg-accent` | `#4C82F7` | `rgba(76, 130, 247, 0.14)` | `rgba(76, 130, 247, 0.35)` | Ação primária, navegação ativa, foco |
| `--dg-accent-hover` | `#6393FA` | — | — | Hover do botão primário |
| `--dg-info` | `#38BDF8` | `rgba(56, 189, 248, 0.12)` | `rgba(56, 189, 248, 0.30)` | Análise, planejamento, execução ativa |
| `--dg-success` | `#34D399` | `rgba(52, 211, 153, 0.12)` | `rgba(52, 211, 153, 0.30)` | Aprovado, concluído, conectado, saudável |
| `--dg-warning` | `#F59E0B` | `rgba(245, 158, 11, 0.13)` | `rgba(245, 158, 11, 0.34)` | Aguardando aprovação, reconectando, modo demonstração, aviso |
| `--dg-danger` | `#F87171` | `rgba(248, 113, 113, 0.12)` | `rgba(248, 113, 113, 0.32)` | Falha, erro crítico, indisponível, ação destrutiva |
| `--dg-neutral` | `#8B98AE` | `rgba(139, 152, 174, 0.12)` | `rgba(139, 152, 174, 0.28)` | Criado, cancelado, ocioso, desabilitado |

### 2.4. Tipografia

Fontes 100% locais (pilha de sistema otimizada por SO — nenhuma chamada externa ao Google Fonts):

| Token | Pilha | Uso |
|---|---|---|
| `--dg-font-sans` | `ui-sans-serif, system-ui, -apple-system, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif` | Interface geral e textos longos |
| `--dg-font-mono` | `ui-monospace, "JetBrains Mono", "Fira Code", "SFMono-Regular", Menlo, Consolas, monospace` | IDs, logs, paths, estados, diffs, comandos CLI, código |

Escala tipográfica:

| Papel | Tamanho | Line-height | Peso | Tracking |
|---|---|---|---|---|
| Page Title | `20px` (`1.25rem`) | `28px` | `600` | `-0.015em` |
| Section Title | `14px` (`0.875rem`) | `20px` | `600` | `-0.01em` |
| Body | `13px` (`0.8125rem`) | `20px` | `400` | `0` |
| Body Strong / Label | `13px` (`0.8125rem`) | `18px` | `500` | `0` |
| Small / Metadata | `12px` (`0.75rem`) | `16px` | `400` | `0` |
| Group Overline | `11px` (`0.6875rem`) | `16px` | `600` | `0.06em` (uppercase) |
| Mono Technical | `12px` (`0.75rem`) | `18px` | `400` | `0` (`font-variant-numeric: tabular-nums`) |

### 2.5. Espaçamento, bordas, raios e elevação

- **Grade de espaçamento:** base `4px` (`4`, `8`, `12`, `16`, `20`, `24`, `32`).
- **Raios de borda:**
  - `--dg-radius-sm`: `4px` (badges, tags, inline code)
  - `--dg-radius-md`: `6px` (botões, inputs, itens de navegação)
  - `--dg-radius-lg`: `8px` (painéis, tabelas container, modais)
- **Largura de borda:** padrão `1px solid var(--dg-border-subtle)`; destaque `1px solid var(--dg-border-default)`.
- **Elevação:**
  - Nível 0 (`--dg-bg-canvas`): fundo da janela.
  - Nível 1 (`--dg-bg-surface` + borda `1px`): painéis e tabelas.
  - Nível 2 (`--dg-bg-elevated` + borda `1px` + `--dg-shadow-overlay: 0 12px 32px rgba(0, 0, 0, 0.45)`): apenas modais, menus flutuantes e tooltips.

### 2.6. Foco e acessibilidade

- `--dg-focus-ring`: `0 0 0 2px var(--dg-bg-canvas), 0 0 0 4px var(--dg-accent)` aplicado via `:focus-visible`.
- Alvo clicável mínimo em controles interativos: `32px` de altura em desktop denso (`36px` para ações primárias).
- Todos os estados de cor são sempre acompanhados por **texto explícito e ícone/forma** (nunca depender apenas de cor).

---

## 3. Mapeamento semântico de estados do domínio

### 3.1. Estados de tarefa (contrato exato do Backend — 11 estados)

| Estado do Backend | Rótulo exibido | Variante semântica | Indicador |
|---|---|---|---|
| `CREATED` | `CREATED` | `neutral` | Círculo vazio |
| `ANALYZING` | `ANALYZING` | `info` | Pulso discreto / busca |
| `PLANNING` | `PLANNING` | `info` | Lista estruturada |
| `WAITING_APPROVAL` | `WAITING_APPROVAL` | `warning` | Destaque de ação pendente |
| `APPROVED` | `APPROVED` | `success` | Check simples |
| `EXECUTING` | `EXECUTING` | `info` | Indicador de atividade ativa |
| `VALIDATING` | `VALIDATING` | `info` | Escudo / verificação |
| `REVIEWING` | `REVIEWING` | `accent` | Revisão técnica |
| `COMPLETED` | `COMPLETED` | `success` | Check preenchido |
| `FAILED` | `FAILED` | `danger` | Alerta de erro |
| `CANCELLED` | `CANCELLED` | `neutral` | Cancelado / tracejado |

### 3.2. Severidades de revisão

| Severidade | Variante | Prioridade visual |
|---|---|---|
| `CRITICAL` | `danger` | Borda esquerda `2px` em `--dg-danger` + badge de alta ênfase |
| `WARNING` | `warning` | Borda esquerda `2px` em `--dg-warning` + badge âmbar |
| `OBSERVATION` / `INFO` | `neutral` / `info` | Borda padrão + badge discreto |

### 3.3. Origem de memória

| Camada de persistência | Distinção visual obrigatória |
|---|---|
| **Memória operacional (H2)** | Badge monoespaçado `H2 · Operational` em tom `info` neutro |
| **Memória externa (Obsidian / Markdown)** | Badge monoespaçado `Vault · Markdown` em tom `accent` (com indicação clara quando desconectado/opcional) |

---

## 4. Catálogo de componentes base

| Grupo | Componentes |
|---|---|
| `components/ui` | `Button`, `Badge`, `Panel` (substituto técnico de cards decorativos), `Separator`, `Skeleton`, `Input`, `Select`, `ConfirmDialog` |
| `components/shared` | `PageHeader`, `TaskStateBadge`, `StatusDot`, `KeyValueRow`, `SafeMarkdown` (na etapa de documentação/memória) |
| `components/feedback` | `LoadingState`, `EmptyState`, `ErrorState`, `BackendUnavailableState`, `DemoModeBanner`, `ConnectionStatus` |
| `app/layout` | `AppShell`, `Sidebar`, `TopBar`, `Breadcrumbs`, `StatusBar`, `ProjectSelector` |

---

## 5. Responsividade

- **Desktop (≥ 1280px):** sidebar fixa de `240px`, conteúdo fluido com largura máxima confortável (`1440px`) em grids operacionais de 2–3 colunas.
- **Laptop / Tablet (768px – 1279px):** sidebar recolhível ou compacta, tabelas com rolagem horizontal segura.
- **Telas menores (< 768px):** drawer lateral acessível via botão no header, preservação de breadcrumbs e barra de status condensada.
