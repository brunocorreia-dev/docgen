# DocGen — Arquitetura de Destino (Backend CLI-first)

| Campo | Valor |
|---|---|
| Documento | Arquitetura de destino do backend |
| Versão | 1.0 |
| Autor | Bruno Correia |
| Status | **Aprovado** (2026-12-19) |
| Data | 2026-12-19 |
| Relacionados | [Decisões propostas](architecture-decisions.md), [Roadmap do backend](../implementation/backend-roadmap.md), [Plano de migração](../implementation/migration-plan.md), [Arquitetura atual (v0.1)](../arquitetura/arquitetura-geral.md), [Modelo de ameaças](../arquitetura/modelo-de-ameacas.md) |

> Convenção: itens marcados com **[D-xx]** dependem de uma decisão ainda não aprovada,
> registrada em [architecture-decisions.md](architecture-decisions.md). O texto descreve a
> **recomendação**; ela só passa a valer após aprovação. Até lá, valem os ADRs aceitos
> (0001 a 0010) e a [arquitetura da v0.1](../arquitetura/arquitetura-geral.md).

---

## 1. Objetivo

O DocGen deixa de ser um aplicativo desktop JavaFX e passa a ser um **ambiente local de
engenharia de software assistida por IA**, operado primeiro pela linha de comando (`docgen`) e,
de forma complementar, por uma GUI Web que consome a API REST do Java Core.

Este documento descreve o destino do **backend**: Java Core, CLI, API REST, Agent Engine,
Memory Engine, Knowledge Engine, serviços Python, persistência e segurança. A GUI Web é
responsabilidade de outro agente (Antigravity) e aparece aqui só como consumidora da API.

## 2. Princípios e consequências verificáveis

| Princípio | Consequência verificável |
|---|---|
| CLI-first | Toda funcionalidade existe primeiro como serviço de aplicação e comando `docgen`; a API expõe os mesmos serviços. Nenhuma regra de negócio vive na CLI, na API ou na GUI. |
| Local-first | Processamento na máquina do usuário; serviços só em `127.0.0.1`; única saída de rede é o download de modelos autorizado (mantém P1/P2 da v0.1). |
| Multiplataforma | Linux, Windows e macOS no CI; caminhos tratados com `java.nio.file`; nenhum comando de shell no código. |
| Independência de interface | O módulo do Core não depende de Picocli, Spring Web nem JavaFX — regra verificada pelo `maven-enforcer-plugin`, como já ocorre com o JavaFX hoje. |
| Modularidade e extensibilidade | Agentes, provedores de memória e provedores de modelo entram por interfaces (SPI); um agente novo não altera o Orchestrator. |
| Segurança por padrão | Controles em código (caminhos, limites, autenticação, aprovação), nunca só em instruções ao modelo. Arquivos, documentos, memória e respostas de modelo são **dados não confiáveis**. |
| Persistência e rastreabilidade | Tarefas, planos, execuções, aprovações e transições ficam no H2 cifrado; toda operação relevante gera evento de auditoria. |
| Execução controlada | Nenhuma escrita sem aprovação; nenhum comando sugerido pelo modelo é executado; comandos só de lista permitida pelo usuário **[D-35]**. |

## 3. Visão de processos

```
                    ┌──────────────── usuário ────────────────┐
                    │                                         │
              terminal: docgen …                      navegador (GUI Web, Antigravity)
                    │                                         │
                    │ (in-process, ou cliente HTTP            │ HTTP + SSE
                    │  quando há servidor ativo [D-30])       │ 127.0.0.1, sessão autenticada [D-31]
┌───────────────────▼─────────────────────────────────────────▼────────────────┐
│ Java Core — uma JVM (Java 21 + Spring Boot)                                  │
│  docgen-cli (Picocli) ─┐                       ┌─ docgen-api (Spring Web)    │
│                        └──► serviços de aplicação ◄──┘   /api/v1 + SSE       │
│        Orchestrator · Agentes · Tarefas · Memória · Conhecimento · Modelos   │
│        Guardião de arquivos · Política de comandos · Auditoria · H2 cifrado  │
└───────────────┬───────────────────────────────┬──────────────────────────────┘
                │ HTTP NDJSON, 127.0.0.1,       │ leitura/escrita controlada
                │ porta dinâmica, token (ADR 0004)                     
┌───────────────▼───────────────┐   ┌───────────▼───────────┐  ┌──────────────────┐
│ docgen-ai (Python, FastAPI)   │   │ Repositórios do       │  │ Vault Obsidian   │
│ pipelines, prompts, agentes   │   │ usuário (projetos)    │  │ <vault>/DocGen/  │
│ sem estado, sem disco, sem H2 │   └───────────────────────┘  └──────────────────┘
└───────────────┬───────────────┘
                │ HTTP 127.0.0.1:11434 (D-23)
          ┌─────▼─────┐
          │  Ollama   │ ── apenas download de modelos autorizado ──► internet
          └───────────┘
```

| Processo | Tecnologia | Papel | Quem inicia |
|---|---|---|---|
| **Java Core** | Java 21, Spring Boot, Picocli, Spring Web (só no modo servidor), H2 + Flyway | Autoridade sobre estado, arquivos, memória, agentes e segurança. | O usuário (`docgen …`, `docgen serve`, `docgen ui`). |
| **docgen-ai** | Python 3.13, FastAPI, Pydantic, httpx2 | Especialista sem estado: prompts, pipelines, validação de saída estruturada, provedores de modelo. | O Java Core, sob demanda (ciclo de vida da v0.1 reaproveitado). |
| **Ollama** | Externo | Executa os modelos locais. | O usuário. |
| **GUI Web** | Definida pelo Antigravity | Apresentação e interação. Sem regra de negócio. | Servida pelo Java Core em `docgen ui` (produção) ou pelo servidor de desenvolvimento do frontend com proxy para a API. |

### 3.1. Modos de execução e coordenação de instância [D-30]

O H2 em modo arquivo só aceita **um processo**, e a v0.1 já usa um bloqueio de instância
(`SingleInstanceLock`). A CLI e o servidor precisam conviver com isso sem abrir o banco em dois
processos:

| Situação | Comportamento recomendado |
|---|---|
| Nenhum DocGen ativo | A CLI executa **em processo**: adquire o bloqueio, inicia o contexto Spring sem servidor web, executa o comando e encerra. |
| `docgen serve` / `docgen ui` ativo | O servidor detém o bloqueio e publica um **arquivo de descoberta** (`<dados>/runtime/server.json`, permissão `0600`, com porta, PID e token). A CLI detecta o servidor e passa a ser **cliente HTTP** da mesma API `/api/v1`. |
| Arquivo de descoberta órfão (processo morto) | A CLI confere o PID e o bloqueio; arquivo inválido é removido e a execução segue em processo. |
| Servidor de outra versão do contrato | A CLI sai com 4 (`SERVER_RUNNING`), com as duas versões na mensagem: não lê respostas de outro contrato nem abre o banco ao lado dele. |

**Implementação (B4).** A CLI só acredita no arquivo de descoberta quando o PID está vivo **e** o
endereço responde `GET /api/v1/system/version` com o token em até 5 s. Qualquer falha leva ao
modo em processo, e quem pega o bloqueio apaga o arquivo que sobrou. No modo cliente, os comandos
`project`, `task`, `plan` e `status` passam por uma interface `Gateway` com duas implementações
(`LocalGateway`, `RemoteGateway`). Um teste roda os mesmos comandos nos dois modos e exige saída,
erro e código de saída iguais. `init`, `analyze` e outro `serve` ainda precisam do Core no
processo e saem com `SERVER_RUNNING` enquanto um servidor roda; a análise vai para o servidor com
os agentes (B7). `Ctrl+C` no modo cliente para de esperar a resposta; o servidor conclui a
transação em andamento.

Comandos que não precisam do Core — `--version`, `--help` e erros de uso — respondem **sem
iniciar o Spring**, para manter a CLI rápida e utilizável em scripts.

Comandos longos (`execute`, `analyze`) no modo em processo rodam em primeiro plano com
progresso; `Ctrl+C` pede cancelamento seguro (mesmo caminho do `cancel` da API) e aguarda um
ponto de parada antes de encerrar.

## 4. Organização do Java Core

### 4.1. Módulos Maven [D-32]

| Módulo | Conteúdo | Pode depender de | Não pode depender de |
|---|---|---|---|
| `docgen-backend` (Core) | Domínio, serviços de aplicação, persistência, guardião de arquivos, cliente da engine, agentes, memória, conhecimento, políticas, eventos. | Spring Boot (core, data-jpa, flyway, validation), H2, JGit, OSHI, JNA, Jackson | Picocli, Spring Web/servidor, JavaFX |
| `docgen-api` (novo) | Controladores REST, DTOs, mapeadores, SSE, tratamento de erros (Problem Details), filtro de segurança da API. | `docgen-backend`, Spring Web MVC | Picocli, JavaFX |
| `docgen-cli` (novo) | Ponto de entrada `main`, comandos Picocli, formatação de saída, cliente HTTP para o modo cliente, composição da aplicação. | `docgen-backend`, `docgen-api`, Picocli | JavaFX |
| `docgen-desktop` (legado) | Interface JavaFX da v0.1. Congelado; removido após a paridade da GUI Web **[D-28]**. | `docgen-backend` | — |

O nome `docgen-backend` é mantido para não quebrar empacotamento, CI e histórico; renomear
para `docgen-core` é opcional e pode ser feito depois, isoladamente.

### 4.2. Camadas dentro do Core

```
 entradas (adaptadores)      docgen-cli  ·  docgen-api
                                   │ chamam apenas ▼
 aplicação                   serviços de aplicação (casos de uso, transações, autorização)
                                   │ usam ▼
 domínio                     Task + máquina de estados · Plan · Execution · Approval ·
                             AgentDefinition · MemoryNote · ProjectKnowledge · políticas
                                   │ portas implementadas por ▼
 infraestrutura (saídas)     JPA/H2/Flyway · EngineClient (Python) · FileGuardian/
                             AuthorizedWriter · MarkdownVaultProvider · CommandRunner ·
                             EventBus/EventStore · relógio
```

Regras:

1. CLI e API chamam somente serviços de aplicação e recebem **DTOs/records de leitura** — nunca
   entidades JPA. Isso já é o padrão da v0.1 (`ProjectInfo`, `OperationInfo`…).
2. A API tem DTOs próprios em `docgen-api`, versionados com o contrato; o Frontend nunca depende
   da estrutura interna dos módulos Java.
3. Pacotes por funcionalidade (como na v0.1). Um teste de varredura de fontes, no mesmo estilo do
   `NoProcessExecutionTest`, impede que pacotes de domínio importem adaptadores.

### 4.3. Pacotes por funcionalidade

| Pacote | Situação | Responsabilidade |
|---|---|---|
| `workspace` | Reaproveitado | Projetos: registrar, listar, inspecionar, configurar, remover registro. |
| `files` | Reaproveitado e estendido | Guardião de arquivos (caminhos, symlinks, `.gitignore`, sensíveis, segredos, limites), inventário, escrita autorizada; passa a aplicar **conjuntos de alterações** de várias arquivos [D-36]. |
| `operations` | Reaproveitado | Registro de cada chamada de IA (5 estados). Uma etapa de tarefa gera operações. |
| `engine` | Reaproveitado | Processo Python, handshake, token, NDJSON, cancelamento, reinício. |
| `ai` → `models` | Adaptado | Estado do Ollama, modelos, hardware, fila de inferência (D-24). |
| `analysis`, `documents`, `requirements`, `chat` | Reaproveitados | Viram capacidades usadas pelos agentes e expostas pela API quando houver caso de uso. |
| `tasks` (novo) | Novo | Tarefa de engenharia, máquina de estados, plano, aprovações, checkpoints. O pacote `tasks` atual (`BackgroundTaskExecutor`, `ThreadGuard`) é renomeado para `concurrency`. |
| `executions` (novo) | Novo | Execução de um plano aprovado: etapas, logs, resultados. |
| `agents` (novo) | Novo | SPI de agentes, registro, Orchestrator, ferramentas, contexto compartilhado. |
| `memory` (novo) | Novo | SPI de provedores, provedor Markdown/Obsidian, índice lexical, busca, escrita controlada. |
| `knowledge` (novo) | Novo | Descoberta, tecnologias, módulos, dependências, mapa arquitetural, recuperação de trechos. |
| `commands` (novo) | Novo, depende de [D-35] | Política de comandos permitidos, execução sem shell com timeout e auditoria. |
| `events` (novo) | Novo | Eventos de domínio, armazenamento limitado para replay e publicação (SSE, CLI). |
| `audit` (novo) | Novo | Trilha de auditoria de operações sensíveis. |
| `system` (novo) | Novo | Versão, saúde, estado agregado, configuração efetiva. |
| `persistence`, `platform`, `logging`, `settings`, `metrics`, `bootstrap`, `shared` | Reaproveitados | Banco cifrado e cofre do sistema, pasta de dados, logs com máscara, configurações, métricas locais, inicialização. `bootstrap` ganha modos CLI/servidor. |

## 5. Fluxo de engenharia e máquina de estados

### 5.1. Do pedido ao relatório

| # | Passo | Quem | Estado da tarefa |
|---|---|---|---|
| 1 | Recebimento da solicitação | CLI/API → `TaskService.create` | `CREATED` |
| 2 | Análise | Orchestrator + Planner (classificação, escopo) | `ANALYZING` |
| 3 | Recuperação de memória | Ferramenta de memória (determinística) | `ANALYZING` |
| 4 | Inspeção do projeto | Knowledge Engine (determinístico) | `ANALYZING` |
| 5 | Planejamento | Planner | `PLANNING` |
| 6 | Avaliação de riscos | Planner + regras determinísticas (arquivos sensíveis, escrita, comandos) | `PLANNING` |
| 7 | Aprovação | Usuário (CLI `plan approve` ou GUI) | `WAITING_APPROVAL` → `APPROVED` |
| 8 | Execução por etapas | Executor (alterações propostas → aprovadas → aplicadas) | `EXECUTING` |
| 9 | Testes | Comandos permitidos [D-35] | `VALIDATING` |
| 10 | Revisão | Reviewer | `REVIEWING` |
| 11 | Correção | Debugger + Executor, com o "sim" do usuário (iterações limitadas) [D-49] | `EXECUTING` |
| 12 | Documentação | Documenter: uma etapa acrescentada **antes** das verificações, para também ser verificada e revisada [D-49] | `EXECUTING` |
| 13 | Registro de memória | Memory Agent (propostas de notas; escrita controlada) | na conclusão |
| 14 | Relatório | Orchestrator (determinístico, a partir do histórico) | `COMPLETED` |

### 5.2. Estados e transições

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> ANALYZING
    ANALYZING --> PLANNING
    PLANNING --> WAITING_APPROVAL
    WAITING_APPROVAL --> APPROVED: aprovar
    WAITING_APPROVAL --> PLANNING: rejeitar com observação
    WAITING_APPROVAL --> EXECUTING: operação aprovada ou recusada
    APPROVED --> EXECUTING
    EXECUTING --> WAITING_APPROVAL: operação exige aprovação
    EXECUTING --> VALIDATING
    VALIDATING --> REVIEWING
    VALIDATING --> EXECUTING: falha de teste (correção)
    REVIEWING --> EXECUTING: alterações pedidas (correção)
    REVIEWING --> COMPLETED
    COMPLETED --> [*]
    CANCELLED --> [*]
    FAILED --> [*]
```

Regras (implementadas em código, como o `OperationState` da v0.1):

| Regra | Detalhe |
|---|---|
| Cancelamento | Qualquer estado não final → `CANCELLED`, e a aprovação pendente é retirada. A etapa em andamento recebe pedido de cancelamento (engine e comandos) antes da transição. A transição é imediata: o Orchestrator vê a decisão, cancela a chamada à engine em andamento e para na verificação seguinte; nada que o agente faça depois muda a tarefa (B7.1). |
| Falha | Qualquer estado não final → `FAILED`, com `failure_code` estável (`ENGINE_UNAVAILABLE`, `INTERRUPTED`, `VALIDATION_ERROR`, `ITERATION_LIMIT`…) e `recoverable`. |
| Aprovação | `WAITING_APPROVAL` guarda o **tipo** da aprovação (`PLAN` ou `OPERATION`) e o objeto aprovado (versão do plano, conjunto de alterações, comando). Aprovar ou recusar uma versão que não é a pendente é recusado (`APPROVAL_OUTDATED`). Plano aprovado → `APPROVED`; plano recusado → `PLANNING`, com o comentário como entrada; operação aprovada ou recusada → `EXECUTING`, que segue com a resposta. A aprovação de plano nunca é dada por `--yes` (D-35). |
| Correção | `VALIDATING → EXECUTING` e `REVIEWING → EXECUTING` contam iterações, e cada correção é aprovada pelo usuário antes. Acima do limite configurado: com uma verificação falhando → `FAILED(ITERATION_LIMIT)`, retomável; com a revisão pedindo mudanças → `COMPLETED`, com os achados abertos [D-49]. |
| Finais | `COMPLETED` e `CANCELLED` são finais. `FAILED` é final, exceto por **retomada** explícita quando `recoverable = true` [D-42]. |
| Auditoria | Toda transição grava `task_transition` (de, para, motivo, ator, instante): é o histórico de estados da tarefa. As decisões e os efeitos fora do banco (tarefa criada, plano enviado, aprovação pedida, concedida ou recusada, cancelamento, falha, retomada, arquivo escrito) vão para `audit_event`, sem conteúdo de arquivo, prompt ou segredo. Cada transição também vira evento de domínio (`domain_event`) na mesma transação: `task.created`, `task.state_changed` e, conforme o destino, `task.failed` ou `task.completed`. A API os transmite por SSE (§10). |

### 5.3. Persistência e recuperação [D-42]

- Cada etapa concluída grava um **checkpoint** (estado, etapas concluídas, resultado estruturado e
  hashes dos arquivos tocados). Checkpoints só existem nos estados de trabalho (`ANALYZING`,
  `PLANNING`, `EXECUTING`, `VALIDATING`, `REVIEWING`).
- Na inicialização, tarefas nesses estados viram `FAILED(INTERRUPTED, recoverable)`, como as
  operações da v0.1. Desde a B7.1, uma tarefa em `CREATED` também: quem ia começá-la não existe
  mais, e ela esperaria para sempre. Nada é retomado automaticamente.
- `docgen task resume <id>` (e `POST /api/v1/tasks/{id}/resume`) volta ao estado e à contagem de
  etapas do último checkpoint, ou a `CREATED` se não houver nenhum. Antes, confere o hash de cada
  arquivo tocado (vale o hash mais recente de cada arquivo). Se algum mudou, a retomada é recusada
  com `RESUME_CONFLICT`, a lista dos arquivos e a tarefa intacta. As saídas são restaurar os arquivos,
  cancelar ou replanejar (`task resume --replan`, desde a B7.2): a tarefa volta a `PLANNING`, e o plano
  novo parte dos arquivos como estão.
- A retomada é uma volta a um checkpoint, não uma transição da tabela acima: o histórico registra
  `FAILED → <estado do checkpoint>` com o ator `USER`.

## 6. Agent Engine

### 6.1. Princípios

1. **O laço dos agentes roda no Java** [D-37]. A engine Python continua sem estado e nunca chama o
   Java (regra da v0.1). Em cada passo, o Java monta o contexto, chama a pipeline do agente na
   engine e recebe uma saída estruturada validada: resposta final **ou** pedidos de ferramenta.
   O Java valida cada pedido contra a política, executa a ferramenta e devolve o resultado no
   passo seguinte, até o limite de passos.
2. **Ferramentas não são agentes.** Ler arquivo, buscar na memória, listar arquivos, calcular
   diff, inventariar, rodar um comando permitido e propor uma alteração são ferramentas
   determinísticas do Java.
3. **O modelo só propõe.** Escrita, comando e registro de memória passam por política e, quando
   exigido, por aprovação do usuário.
4. **Desacoplamento do provedor.** Agentes dependem de uma porta `AgentModelGateway`; a
   implementação usa a engine, que usa `ModelProvider` (Ollama hoje). Nenhum agente conhece o Ollama.

### 6.2. Papéis

| Agente | Tipo | Entrada | Saída |
|---|---|---|---|
| **Orchestrator** | **Determinístico** (serviço Java, sem LLM) [D-38] | Tarefa, estado, resultados | Próximo agente, transições, checkpoints, relatório final. |
| **Planner** | LLM + regras | Pedido, contexto do projeto, memória | Plano: etapas, arquivos afetados, riscos, critérios de aceitação. |
| **Executor** | LLM + ferramentas | Plano aprovado, etapa | Conjunto de alterações proposto (diff) e registro das operações. |
| **Reviewer** | LLM + regras | Alterações, plano, critérios | Achados (segurança, qualidade, arquitetura, testes) e veredito. |
| **Debugger** | LLM + ferramentas | Falha (saída de teste, erro) | Causa provável, correção proposta, validação. |
| **Documenter** | LLM | Alterações aplicadas, documentos | Alterações de documentação (entram como etapas do plano). |
| **Memory Agent** | Busca determinística + LLM só para resumir [D-38] | Tarefa concluída, decisões | Propostas de notas (decisões, progresso, problemas). |

### 6.3. Contexto compartilhado e extensibilidade

- `TaskContext`: pedido, mapa do projeto, trechos, notas da memória, plano recusado e resultados das
  ferramentas, dentro do orçamento de tokens do modelo. Quando não cabe, saem primeiro os resultados
  mais antigos. Ele **não** é gravado: o checkpoint guarda só as referências, e uma retomada lê de
  novo o que está no disco (D-47).
- Um agente é um bean `AgentDefinition` (id, nome, descrição, capacidades, limite de passos). As
  capacidades decidem quais ferramentas ele recebe. Adicionar um agente não muda o banco nem a fila; o
  Orchestrator só precisa saber em que estado chamá-lo.
- Atividades de agente e chamadas de ferramenta são gravadas (`agent_activity`, V9) e publicadas como
  eventos (`agent.activity`, `tool.result`).

### 6.4. O que existe hoje (B7.3)

| Parte | Como funciona |
|---|---|
| `Orchestrator` | Reage às decisões do **usuário** já gravadas (tarefa criada, plano recusado, tarefa retomada ou cancelada). Uma tarefa por vez, numa thread própria, que é esperada no encerramento e nunca interrompida: interromper uma escrita faz o H2 fechar o arquivo |
| Planner | Até 8 passos. Cada passo é uma chamada à engine (`POST /v1/agents/planner/step`), que devolve de 1 a 3 pedidos de ferramenta **ou** o plano. Um plano inválido volta ao modelo com o motivo |
| Ferramentas | `list_files`, `read_file`, `search_code`, `search_memory`: um argumento de texto cada, só leitura, sobre o inventário do guardião. Um pedido fora da lista é recusado, auditado (`TOOL_REFUSED`) e devolvido ao modelo como aviso |
| Riscos | O Java acrescenta os que consegue conferir sozinho, marcados com `[DocGen]` |
| Executor | Uma etapa do plano por vez. Devolve pedidos de ferramenta **ou** alterações: criar, trocar um trecho que existe no arquivo, apagar. O Java confere e calcula o diff antes de o usuário ver; o que não passa volta ao modelo com o motivo |
| Operações | Pacote `executions` (V10). Cada operação (`CHANGE_SET`, `DELETION` ou `COMMAND`) tem um número por tarefa e uma aprovação própria. A escrita confere o hash de cada arquivo, é tudo ou nada e pode ser repetida depois de uma queda |
| Comandos | Pacote `commands` (V11): declarados por projeto, desligados por padrão, sem shell, com tempo limite, ambiente filtrado e saída limitada e mascarada. O modelo só escolhe pelo nome. Os de verificação rodam em `VALIDATING`, depois da última etapa |
| Documenter | Depois da última etapa do plano, propõe alterações só em arquivos que o mapa do projeto reconhece como documentação; o Java recusa os outros. Recusado duas vezes, fica de fora |
| Debugger | Recebe a saída das verificações que falharam, lê o que precisar e devolve a causa provável com uma correção, ou diz que mudar arquivos não resolve. A correção é uma operação `CORRECTION`: aprovada, vira mais uma etapa do Executor |
| Reviewer | Compara cada arquivo antes da execução com o que está no disco e devolve achados. O Java calcula o veredito e acrescenta achados por regra. Fica na tabela `review` (V13) |
| Evidência | Uma verificação ou revisão guarda o hash do conteúdo do projeto em que rodou (V14) e só conta enquanto ele for o do disco. Um só componente decide isso para a revisão, o histórico e o relatório |
| Memória da tarefa | Um relatório montado pelo Java e, do Memory Agent, até 3 notas propostas, sem repetir as que já existem. Tudo é gravado na mesma transação que leva a tarefa a `COMPLETED`: uma tarefa cancelada ou interrompida não deixa nada. O arquivo no vault vem logo depois do commit |
| Análise do projeto | Pacote `analysis`: a mesma análise do `docgen analyze`, pedida pela API e acompanhada pelo id |
| Interfaces | `POST /tasks`, `GET /agents`, `GET /tasks/{taskId}/activity`, `POST /tasks/{taskId}/execute` e os endpoints de Executions; `docgen plan "<pedido>"`, `docgen agent list/status`, `docgen execute`, `docgen operation`, `docgen project command`, `docgen review`, `docgen debug` |

As regras de detalhe estão na [D-48](architecture-decisions.md#d-48) e na
[D-49](architecture-decisions.md#d-49). A revisão é uma ajuda, não uma barreira: quem decide é o
usuário, a cada aprovação. Documenter, Reviewer e Memory Agent nunca derrubam a tarefa; se um deles não
consegue terminar, o histórico diz.

**Limite aceito:** o DocGen não é um sandbox. Um comando declarado roda código do projeto com as
permissões do usuário, inclusive o código que um agente propôs e o usuário aprovou.

## 7. Memory Engine

### 7.1. Provedores

| Provedor | Uso | Observação |
|---|---|---|
| `MarkdownVaultProvider` | Primeiro provedor; vault Obsidian conectado | Lê e escreve Markdown no namespace `<vault>/DocGen/`; não depende do Obsidian estar aberto. |
| Memória interna | Sem vault conectado [D-39] | Mesmas notas guardadas no H2 cifrado; vão para o vault ao conectar só se o usuário pedir [D-45]. |

A memória operacional (tarefas, sessões, execuções) tem como fonte da verdade o **H2**; as notas
em `Sessions/` são relatórios derivados, legíveis por humanos.

### 7.2. Namespace e formato

```
<vault>/
└── DocGen/
    ├── Global/        preferências, princípios, convenções
    ├── Projects/<slug>/  objetivos, stack, arquitetura, contexto, Decisions/ (ADRs)
    ├── Agents/        notas por agente (aprendizados, limites)
    └── Sessions/      progresso, tarefas, problemas (relatórios)
```

Cada nota escrita pelo DocGen tem frontmatter YAML com `docgen_id`, `title`, `category`, `project`,
`source` (agente, tarefa, usuário), `created`, `updated`, `docgen_hash` e `docgen_managed: true`.

### 7.3. Regras

| Regra | Implementação |
|---|---|
| Não modificar notas arbitrárias | Escrita só dentro de `<vault>/DocGen/`, com o mesmo controle de caminho do guardião (real path, contenção, sem symlinks). |
| Preservar edições do usuário | Toda escrita compara o arquivo com a última versão que o DocGen leu ou gravou; se ele mudou, a escrita é recusada (`NOTE_CONFLICT`). A mudança de um agente numa nota que o usuário editou vira proposta de revisão [D-45]. |
| Identificar origem e data | Frontmatter obrigatório; validado ao escrever. |
| Evitar duplicações | Chave natural por categoria/projeto/título normalizado (`NOTE_EXISTS`). Antes de uma proposta do Memory Agent, o Java procura notas parecidas do projeto e, se achar, não cria outra (D-49). |
| Escrita controlada | Notas propostas por agentes ficam pendentes até aprovação, exceto categorias configuradas como automáticas (ex.: relatório de sessão). |
| Busca | Índice lexical (BM25) no H2 [D-41], atualizado por mtime/hash; embeddings ficam fora até haver justificativa medida. |
| Desconectar | Remove a configuração e o índice; as notas permanecem no vault. |
| Escopo de leitura | Só o namespace `DocGen/` por padrão; pastas adicionais apenas por opt-in, somente leitura [D-40]. |
| Dados não confiáveis | Conteúdo de memória vai ao modelo como dado (mensagem de usuário delimitada), nunca como instrução de sistema — mesma regra do `chat-v2`. A memória ainda não chega a nenhum modelo: isso começa na B7. |

### 7.4. Situação

Implementado na B5 (2026-12-21): catálogo e provedores, vault, busca lexical, escrita controlada, API
`/api/v1/memory` e comandos `docgen memory`. O que falta está no
[roadmap](../implementation/backend-roadmap.md#b5--memory-engine).

## 8. Knowledge Engine

Analisa o projeto sem carregar o repositório inteiro no contexto do modelo.

| Capacidade | Base existente | B6 ([D-46](architecture-decisions.md#d-46)) |
|---|---|---|
| Descoberta de arquivos | `RepositoryInventory`, `IgnoreRules` (JGit), limites | Inventário com data de modificação; só o que mudou é relido. |
| Arquivos ignorados e sensíveis | `IgnoreRules`, `SensitiveFiles`, `SecretRedactor` | Mesma política: todo conteúdo passa pelo `FileGuardian`, já redigido. |
| Tecnologias e dependências | Analisadores Python (`languages`, `manifests`, `technologies`) no `docgen analyze` (D-05) | Leitura de manifestos no Java (Maven, npm, Python, Gradle), sem engine; dependências internas e externas por módulo. |
| Módulos | — | Um módulo por manifesto; pai e filho só quando um manifesto declara. |
| Mapa arquitetural | Relatório narrativo da análise (v0.1) | Snapshot determinístico persistido (`knowledge_snapshot`): módulos, dependências, pontos de entrada, tecnologias, documentação. |
| Recuperação de trechos | `ContextPackage` (pacote fixo) | Fragmentação por seção/declaração e busca lexical (BM25) em memória, com orçamento em tokens. |
| Documentação | — | README, `docs/`, ADRs, CHANGELOG, contratos OpenAPI. |

O Java continua sendo o único leitor do disco (D-05): a engine recebe apenas conteúdo filtrado.

Implementado na B6 (2026-12-22), no pacote `backend.knowledge`: `ArchitectureService` (mapa e
snapshot), `SnippetService` (trechos), as operações da tag Architecture (contrato `0.4.0-draft`),
`docgen architecture` e `docgen project search`. Usar os trechos no contexto dos agentes é da B7.

## 9. Serviços Python e modelos

- **Um único serviço Python** (`docgen-ai`), estendido com pipelines de agentes
  (`/v1/agents/<papel>/step`), em vez de vários processos. Mais processos só com necessidade medida.
- Ciclo de vida reaproveitado da v0.1: início sob demanda, handshake pelo stdin, token por sessão,
  health check, timeouts, reinício limitado, encerramento por `shutdown` e EOF.
- O Python **não acessa o H2** nem o disco do usuário (inalterado).
- Contrato Java ↔ Python continua em `contracts/engine-api/` (OpenAPI escrito à mão, exemplos
  testados nos dois lados, NDJSON). As pipelines de agentes entram como versão MINOR (aditiva) ou
  `v2` se exigirem quebra.
- Provedores: `ModelProvider` (Python) já abstrai o Ollama; um provedor novo entra sem mudar
  pipelines nem agentes. Provedores remotos continuam fora do escopo (P1/P2).
- Saídas de modelo são validadas por esquema na engine **e** no Java antes de qualquer uso.

## 10. API REST e eventos

Detalhes normativos em [`docs/api/openapi.yaml`](../api/openapi.yaml) (fonte da verdade, OpenAPI 3.1
escrito à mão, em rascunho desde 2026-12-19), [`api-conventions.md`](../api/api-conventions.md) e
[`frontend-integration.md`](../api/frontend-integration.md). Linhas gerais:

| Aspecto | Proposta |
|---|---|
| Prefixo e versão | `/api/v1`; mudança incompatível gera `/api/v2`, com período de convivência. |
| Recursos | `system`, `projects`, `tasks`, `executions`, `agents`, `memory`, `architecture`, `models` — só os endpoints com caso de uso implementado. |
| Formato | JSON, `camelCase`, IDs UUID, instantes ISO 8601 em UTC, enums em `UPPER_SNAKE_CASE`. |
| Erros | Problem Details (RFC 9457) com `code` estável, `traceId` e erros de validação por campo. |
| Listas | Paginação por cursor, `limit` máximo, ordenação e filtros explícitos por recurso. |
| Tempo real | **SSE** [D-34]: `GET /api/v1/events` (e `?taskId=`), evento com `id`, `type`, `timestamp`, `taskId`, `executionId`, `payload`. Os eventos ficam na tabela `domain_event`, gravados na mesma transação da mudança; o id segue a ordem dos commits, então quem lê nunca vê um id maior antes de um menor. Replay por `Last-Event-ID` sobre pelo menos os últimos 10 000 ids; fora disso, `stream.reset` e a GUI recarrega pelo REST. Cada stream roda na sua thread virtual e espera o próximo commit, sem fila em memória; termina com o logout da sessão ou a parada do servidor. No máximo 4 streams por cliente. Sem WebSocket. |
| Limites | Tamanho máximo de corpo, limite de taxa por sessão, timeouts. |
| Compatibilidade | Mudanças registradas em changelog do contrato e comunicadas ao Frontend antes do merge. |

## 11. Persistência

- H2 em arquivo, cifrado (ADR 0008), chave no cofre do sistema (ADR 0009), Flyway como única forma
  de mudar o esquema, backup antes de migrar (ADR 0003). **Migrações V1–V4 nunca são editadas.**
- Novas tabelas (Flyway V5 em diante, por fase): `task`, `task_transition`, `task_checkpoint`,
  `plan`, `plan_step`, `approval`, `execution`, `execution_step`, `execution_log`,
  `agent_activity`, `domain_event`, `audit_event`, `memory_source`, `memory_note`,
  `memory_index_term`, `knowledge_snapshot`, `command_definition`. Os trechos do Knowledge Engine
  não têm tabela: o índice fica em memória (D-46).
- Markdown (vault) para conhecimento persistente; sistema de arquivos para projetos e artefatos.

## 12. Segurança

### 12.1. Novas fronteiras de confiança

| Fronteira | Travessia | Controle principal |
|---|---|---|
| B1–B6 | As da v0.1 | Mantidos ([modelo de ameaças](../arquitetura/modelo-de-ameacas.md)). |
| **B7** | Navegador/CLI → API do Java | Bind em `127.0.0.1`; token de sessão (CLI) e cookie `HttpOnly; SameSite=Strict` obtido por código de lançamento de uso único (GUI); validação de `Host` (anti DNS rebinding) e de `Origin` em requisições que alteram estado; sem CORS amplo; limites de corpo e taxa [D-31]. |
| **B8** | Java ↔ vault Obsidian | Escrita só no namespace; preservação de edições; vault tratado como não confiável na leitura. |
| **B9** | Java → processo de comando | Só comandos de lista definida pelo usuário, sem shell, diretório e ambiente controlados, timeout, saída limitada e mascarada, aprovação [D-35]. |
| **B10** | Executor → arquivos do projeto | Conjunto de alterações com diff, aprovação, hash esperado, escrita atômica, versão anterior guardada [D-36]. |

### 12.2. Controles exigidos

Path traversal e symlinks (guardião existente), controle de acesso ao filesystem por raiz
autorizada, proteção de configurações (pasta de dados `0700`, arquivo de descoberta `0600`),
redação de segredos nos logs (`MaskingMessageConverter`), política de autorização de comandos,
aprovação de operações destrutivas, timeouts em toda chamada externa, trilha de auditoria e
validação de conteúdo retornado por modelos. Conteúdo recuperado (arquivos, memória, documentos)
nunca altera políticas internas: políticas são código, não prompt.

## 13. Distribuição

- `jpackage` continua produzindo instaladores com Java e a engine embutidos (P10). A CLI é um
  segundo lançador do pacote, `docgen-cli`, com o mesmo runtime e a mesma engine; o usuário a chama
  como `docgen` por um link no `PATH` ou, no Windows, pela pasta `bin` do pacote. O nome evita a
  colisão com `DocGen` nos sistemas de arquivos que não diferenciam maiúsculas de minúsculas (macOS e
  Windows). Enquanto o desktop JavaFX estiver no pacote, os dois lançadores dividem a mesma pasta de
  jars e o mesmo class path [D-43].
- Tempo de partida: `--version` e `--help` não iniciam o Spring; os demais comandos levam 4–5 s
  sem o servidor local [D-44].
- A GUI Web, quando existir, é empacotada como arquivos estáticos servidos pelo Java Core em
  `docgen ui`; o build do frontend é responsabilidade do Antigravity.
- O executável desktop JavaFX sai dos instaladores quando a GUI Web atingir paridade [D-28].

## 14. O que muda e o que permanece

| Permanece (ADRs aceitos) | Muda (decisões propostas) |
|---|---|
| Java como autoridade; engine Python sem estado (ADR 0001, 0004) | Interface principal: CLI + GUI Web em vez de JavaFX (substitui ADR 0002) [D-28] |
| H2 + Flyway, cifrado, cofre do sistema (ADR 0003, 0008, 0009) | Servidor HTTP no Java, só no modo servidor (revoga D-01) [D-29] |
| Local-first, Ollama, loopback (ADR 0005, D-23) | Coordenação CLI/servidor sobre um banco de processo único [D-30] |
| Só o Java lê o disco (D-05); contrato engine escrito à mão (D-06); NDJSON (D-07) | Execução de comandos permitidos (altera o "fora do escopo" da v0.1) [D-35] |
| Escrita autorizada com diff e versão (ADR 0010) | Escrita fora do repositório: vault Obsidian [D-39, D-40] |
