# DocGen — Roadmap do Backend (CLI-first)

| Campo | Valor |
|---|---|
| Documento | Roadmap de implementação do backend |
| Status | **Aprovado** (2026-12-19) |
| Data | 2026-12-19 |
| Branch | `backend` (antes `feat/backend-core`); PR para a `main` ao fim de cada entrega |
| Relacionados | [Arquitetura de destino](../architecture/target-architecture.md), [Decisões propostas](../architecture/architecture-decisions.md), [Plano de migração](migration-plan.md) |

## 1. Regras

- **Uma fase por vez.** Uma fase só começa depois da anterior aprovada pelo autor no PR.
- **Nada declarado sem validação.** Um comando só aparece no `docgen --help`, e um endpoint só
  entra no contrato como estável, quando tem implementação real e testes passando.
- **Definição de Pronto da v0.1 continua valendo** ([plano de implementação](../planejamento/plano-de-implementacao.md#definição-de-pronto-dod--vale-para-toda-tarefa-de-implementação)):
  critérios demonstráveis, testes de erro, controles de segurança testados, documentação, revisão
  do autor.
- Cada fase termina com o **relatório por etapa** (objetivo, arquivos, funcionalidades, decisões,
  testes, resultados, problemas, pendências, impacto na API, próxima etapa).
- O desktop JavaFX continua compilando e com testes verdes até a sua remoção (D-28).

## 2. Linha de base medida (2026-12-19, `main` em `1474ef4`)

| Suíte | Comando | Resultado |
|---|---|---|
| Backend Java | `./mvnw -B -pl docgen-backend verify` | 294 testes, 0 falhas, 5 pulados (cofre do sistema e um caso por SO) |
| Desktop JavaFX | `xvfb-run -a ./mvnw -B -pl docgen-desktop -am verify` | 93 testes, 0 falhas |
| Engine Python | `uv run pytest` (em `docgen-ai/`) | 317 passaram, 1 pulado, 5 desmarcados (`ollama`, manuais) |

Não executados aqui: testes do cofre real (exigem Secret Service/Keychain), testes com Ollama real
e os testes de fumaça dos instaladores (rodam no CI nos três sistemas).

## 3. Fases

```mermaid
flowchart LR
    B0["B0 Auditoria"] --> B1["B1 Arquitetura"]
    B1 --> B2["B2 Core + CLI"]
    B2 --> B3["B3 Persistência<br/>e tarefas"]
    B3 --> B4["B4 Contrato<br/>e API"]
    B4 --> B5["B5 Memory"]
    B5 --> B6["B6 Knowledge"]
    B6 --> B7["B7 Agent Engine"]
    B7 --> B8["B8 Serviços Python"]
    B8 --> B9["B9 Integrações"]
    B9 --> B10["B10 Estabilização"]
    B1 -. "rascunho do contrato<br/>(proposta)" .-> B4
```

| Fase | Prioridade do pedido | Objetivo | Marco de saída |
|---|---|---|---|
| B0 | 1. Auditoria | Diagnóstico e plano | Estes quatro documentos aprovados |
| B1 | 2. Arquitetura | Decisões D-28 a D-43 tomadas; ADRs 0011+; modelo de ameaças atualizado | ADRs aceitos |
| B2 | 3. Java Core e CLI | Módulos `docgen-cli`/`docgen-api`, bootstrap por modo, primeiros comandos reais | `docgen init`, `project …`, `status` funcionando nos 3 SOs |
| B3 | 4. Persistência | Tarefas, máquina de estados, aprovações, checkpoints, auditoria | Tarefas persistentes e recuperáveis, testadas |
| B4 | 5. Contrato OpenAPI | `docs/api/*`, modo servidor, segurança da API, SSE | Contrato v1 publicado ao Frontend com testes de conformidade |
| B5 | 6. Memory Engine | Provedores, vault Obsidian, índice e busca | `docgen memory …` funcionando com e sem vault |
| B6 | 7. Knowledge Engine | Mapa do projeto e recuperação de trechos | `docgen analyze`/`architecture` sobre o snapshot |
| B7 | 8. Agent Engine | Orchestrator, agentes, ferramentas, comandos permitidos | `plan`/`execute`/`review`/`debug` com `FakeProvider` |
| B8 | 9. Serviços Python | Pipelines de agentes, contrato da engine, Ollama | Agentes com modelo real |
| B9 | 10. Integrações | GUI (`docgen ui`), Obsidian real, Ollama real, ponta a ponta | Fluxo completo nos 3 SOs |
| B10 | 11. Estabilização | Auditoria, empacotamento, remoção do desktop, release | Versão 0.2.0 |

**Ajuste proposto (precisa de aprovação):** como o Frontend começa em paralelo, publicar em B1/B2
um **rascunho** do contrato (System, Projects, Tasks e envelope de eventos), marcado como
`x-status: draft`, para o Antigravity trabalhar com mocks. A fase B4 o torna estável. Sem esse
ajuste, o Frontend fica sem contrato até o fim da B3.

## 4. Detalhamento

### B1 — Arquitetura

| Tarefa | Entrega |
|---|---|
| B1-T1 | ADR 0011 (CLI-first + GUI Web; substitui 0002), 0012 (servidor HTTP; revoga D-01), 0013 (modelo de processo), conforme D-28 a D-30 aprovadas. |
| B1-T2 | ADRs das demais decisões estruturais aprovadas (D-31, D-35, D-36/D-37, D-39/D-41). |
| B1-T3 | Modelo de ameaças com as fronteiras B7 a B10 e ameaças/controles/testes de cada uma. |
| B1-T4 | Visão e escopo, README e CONTRIBUTING alinhados à nova direção. |
| B1-T5 | (Se aprovado) rascunho do contrato para o Frontend. |

**Aceite:** nenhum ADR em "Proposto" bloqueando a B2; documentos sem contradição entre si.

### B2 — Java Core e CLI

| Tarefa | Entrega |
|---|---|
| B2-T1 | Módulos `docgen-api` e `docgen-cli` no reactor; regras do enforcer (D-32); `tasks` → `concurrency`. |
| B2-T2 | `DocGenBootstrap` com modos `CLI`, `SERVER`, `DESKTOP` (headless por modo); desktop segue funcionando. |
| B2-T3 | Picocli: `docgen --version`, `--help` sem iniciar o Spring; ajuda por comando; validação de argumentos. |
| B2-T4 | Códigos de saída padronizados (tabela abaixo); erros sem stack trace na saída padrão, com detalhe no log. |
| B2-T5 | Saída legível e saída para scripts: `--output json` em todos os comandos de leitura; `--no-color`; `--yes`/`--non-interactive` para scripts. |
| B2-T6 | `docgen init` (pasta de dados, banco, cofre, verificação de engine/Ollama; idempotente). |
| B2-T7 | `docgen project add <caminho>`, `project list`, `project inspect [<id\|caminho>]` sobre `ProjectService`. |
| B2-T8 | `docgen status` (banco, cofre, engine, Ollama, projetos, tarefas ativas). |
| B2-T9 | `docgen analyze` sobre o `AnalysisService` existente (relatório + arquivos enviados/excluídos). |
| B2-T10 | Cancelamento seguro por `Ctrl+C` (pedido de cancelamento + espera limitada) nas operações longas. |
| B2-T11 | Lançador `docgen` no empacotamento e medição do tempo de partida (D-43). |

Códigos de saída propostos:

| Código | Significado |
|---|---|
| 0 | Sucesso |
| 1 | Erro inesperado (detalhe no log) |
| 2 | Uso incorreto (argumentos inválidos) |
| 3 | Recurso não encontrado (projeto, tarefa, nota) |
| 4 | Estado inválido ou conflito (transição proibida, outra instância, versão desatualizada) |
| 5 | Dependência indisponível (engine, Ollama, vault) |
| 6 | Aprovação necessária em modo não interativo |
| 130 | Interrompido pelo usuário (`Ctrl+C`) |

**Testes:** unidade dos comandos (Picocli `CommandLine.execute` com serviços falsos), integração com
contexto Spring real e banco temporário, saída JSON estável (snapshot), códigos de saída, CLI nos 3
SOs no CI. **Aceite:** comandos da B2 funcionando no Linux, Windows e macOS; desktop verde.

**Situação em 2026-12-19:**

| Tarefa | Situação |
|---|---|
| B2-T1 | **Parcial.** `docgen-cli` no reactor, enforcer sem JavaFX, `tasks` → `concurrency`. O `docgen-api` foi para a B4, junto com o primeiro endpoint: criá-lo agora só traria Spring Web e Tomcat sem nada para servir |
| B2-T2 | **Parcial.** Modos `CLI` e `DESKTOP`. O modo `SERVER` entra na B4, pelo mesmo motivo |
| B2-T3 a B2-T10 | **Feito.** Comandos e opções no [guia da CLI](../cli/README.md) |
| B2-T11 | **Parcial.** O lançador `docgen-cli` está nos três pacotes, com teste de fumaça no app-image e no app instalado. No Linux e no macOS, o usuário cria o link `docgen`. No Windows, o pacote traz `bin\docgen.exe`, numa pasta própria porque a do app no `PATH` acharia `DocGen.exe` ([D-43](../architecture/architecture-decisions.md#d-43)). Nenhum instalador muda o `PATH`; se o MSI deve registrar a pasta (recursos WiX do `jpackage`), isso fica para a B10, com o resto do empacotamento da CLI. Os comandos que abrem o Core levam 4–5 s, acima da meta de ~2 s ([D-44](../architecture/architecture-decisions.md#d-44), aceita: a B4 mede de novo com o servidor ativo) |

Testes: 105 na CLI, com Picocli e o Core real num banco temporário, e um processo real para
`Ctrl+C`. Os testes de fumaça do pacote cobrem os comandos nos três sistemas. O JSON tem asserções
campo a campo, mas ainda não tem snapshot nem verificação contra o OpenAPI; a conformidade com o
contrato entra na B4 (D-33).

### B3 — Persistência e tarefas

| Tarefa | Entrega |
|---|---|
| B3-T1 | Flyway V5: `task`, `task_transition`, `task_checkpoint`, `plan`, `plan_step`, `approval`, `audit_event`. |
| B3-T2 | `TaskState` com os 11 estados e as transições da [arquitetura de destino §5.2](../architecture/target-architecture.md#52-estados-e-transições), testada exaustivamente (todos os pares origem → destino). |
| B3-T3 | `TaskService`: criar, listar (cursor), detalhar, aprovar plano (com versão), rejeitar, cancelar, retomar. |
| B3-T4 | Recuperação na inicialização (D-42) e retomada explícita com verificação de hash. |
| B3-T5 | Trilha de auditoria para transições, aprovações e escritas. |
| B3-T6 | Comandos `docgen plan show <id>`, `plan approve <id>`, `task list`, `task cancel`, `task resume` — o `plan "<pedido>"` só entra na B7, quando o Planner existir. |

**Aceite:** tarefa sobrevive a reinício; transição proibida devolve erro estável; nenhuma entidade
JPA sai do Core.

**Situação em 2026-12-19:**

| Tarefa | Situação |
|---|---|
| B3-T1 | **Feito.** `V5__tasks.sql` cria as sete tabelas. `audit_event` não tem chave estrangeira, para sobreviver à remoção de um projeto ou tarefa |
| B3-T2 | **Feito.** `TaskState` com os 11 estados; o teste cobre os 121 pares origem → destino. Inclui `WAITING_APPROVAL → EXECUTING`, a volta depois de uma aprovação de operação, que faltava no diagrama da arquitetura |
| B3-T3 | **Feito.** `TaskService` (pedidos do usuário) e `TaskWorkflow` (passos dos agentes, usado a partir da B7). Aprovação e recusa exigem a versão pendente (`APPROVAL_OUTDATED`); correções acima do limite falham com `ITERATION_LIMIT` |
| B3-T4 | **Feito.** Na partida, tarefas em estado de trabalho viram `FAILED(INTERRUPTED, recoverable)`. `resume` volta ao último checkpoint (ou `CREATED`) depois de conferir os hashes; um conflito lista os arquivos e não muda a tarefa |
| B3-T5 | **Feito.** `audit_event` registra decisões e escritas; o `AuthorizedWriter` publica cada escrita, e a trilha a grava numa transação própria, para que um rollback não apague o registro de algo que já está no disco |
| B3-T6 | **Feito.** `task list/show/history/cancel/resume` e `plan show/approve/reject`, no [guia da CLI](../cli/README.md). `--yes` nunca aprova um plano; a aprovação diz a versão lida. Nenhum comando cria tarefa antes da B7 |

Aceite: a tarefa sobrevive a um reinício (o teste abre o Core duas vezes sobre a mesma pasta de
dados); uma transição proibida devolve `INVALID_STATE` (código 4 na CLI, `409` no contrato); as
entidades JPA são privadas do pacote, então o compilador impede que saiam do Core.

Fica para depois:

- o cancelamento assíncrono de uma etapa em andamento, o ator `AGENT` e o `taskId` nas escritas,
  porque só existem quando os agentes rodam (B7);
- o replanejamento depois de um `RESUME_CONFLICT` (B7);
- a recusa de remover um projeto com tarefa ativa (`TASK_ACTIVE`), que pertence ao endpoint de
  remoção (B4);
- a publicação das transições como eventos SSE (B4);
- as aprovações de operação na CLI, que só aparecem quando o Executor pede uma (B7).

Testes: 350 no backend e 121 na CLI, com o Core real num banco temporário. Os 5 ignorados no
backend dependem do sistema: testes só para Windows (cofre de chaves), um de permissão que não vale
para o usuário `root` e um de link simbólico. Dos novos, 56 são das tarefas: máquina de estados
(8), esquema (6), serviço (11), passos dos agentes (9), recuperação com reinício (3), trilha de
auditoria (3) e os comandos `task` (9) e `plan` (7). A CLI testa os códigos de erro pela saída JSON
e as mensagens pela saída de texto.

O contrato passou para `0.1.2-draft`, só com descrições ([changelog](../api/CHANGELOG.md)).

### B4 — Contrato OpenAPI e API REST

| Tarefa | Entrega |
|---|---|
| B4-T1 | `docs/api/openapi.yaml` (OpenAPI 3.1), `api-conventions.md`, `frontend-integration.md`, exemplos. |
| B4-T2 | Modo servidor (`docgen serve [--port]`), arquivo de descoberta, CLI em modo cliente (D-30). |
| B4-T3 | Segurança da API (D-31): token, código de lançamento → cookie, `Host`/`Origin`, limites de corpo e taxa. |
| B4-T4 | Endpoints System, Projects, Tasks (os de casos de uso já implementados). |
| B4-T5 | SSE com envelope único, persistência limitada e replay (D-34). |
| B4-T6 | Problem Details, validação (Bean Validation), paginação por cursor, filtros e ordenação. |
| B4-T7 | Testes de conformidade contrato ↔ controladores ↔ exemplos (D-33); testes de segurança da API. |

**Aceite:** o Frontend consegue gerar um cliente TypeScript do contrato e consumir os endpoints
publicados; mudanças seguem o processo de compatibilidade (atualizar contrato, motivo, endpoints
afetados, exemplos, aviso ao Frontend).

**Situação em 2026-12-21:**

| Tarefa | Situação |
|---|---|
| B4-T1 | **Feito.** Contrato `0.2.0-draft`, convenções, [guia do Frontend](../api/frontend-integration.md) (com a sessão de desenvolvimento provisória) e [changelog](../api/CHANGELOG.md) |
| B4-T2 | **Feito.** `docgen serve [--port]` em `127.0.0.1` (porta 7311 por padrão); arquivo de descoberta `runtime/server.json` (`0600`, com o token). Com o servidor rodando, `project`, `task`, `plan` e `status` passam por ele, com a mesma saída do modo em processo. Um arquivo deixado por um servidor morto é removido por quem pega o bloqueio; um servidor de outro contrato sai com `SERVER_RUNNING`. `init`, `analyze` e um segundo `serve` saem com `SERVER_RUNNING` enquanto um servidor roda |
| B4-T3 | **Feito, com uma lacuna.** Token para a CLI e cookie de sessão por código de lançamento; `Host`, `Origin` e `Sec-Fetch-Site` conferidos; sem CORS; corpo de até 1 MiB; 20 requisições/s com rajada de 40. Nenhum comando emite o código de lançamento antes do `docgen ui` (B9) |
| B4-T4 | **Feito.** System (`health`, `version`, `status`), Projects (listar, criar, detalhar, alterar, remover com `TASK_ACTIVE`, inspecionar) e Tasks (listar com `idPrefix`, detalhar, transições, plano, aprovar, recusar, cancelar, retomar). `POST /tasks` e `GET /agents` ficam `planned` até a B7 |
| B4-T5 | **Feito.** `GET /events` com replay por `Last-Event-ID`, ids na ordem dos commits e `stream.reset` quando o replay não alcança. Por enquanto só saem os eventos de tarefa |
| B4-T6 | **Feito.** Problem Details com `code` estável, Bean Validation, cursor opaco ligado à ordenação, filtros e ordenação |
| B4-T7 | **Feito.** `ContractConformanceTest` passa por todas as operações servidas num servidor real, com sucesso e erro, e valida cada resposta contra o schema; confere também os exemplos e que as rotas mapeadas são exatamente as operações que não estão `planned`. Testes de segurança para `Host` (DNS rebinding), `Origin`, token, sessão e limites |

Aceite: os tipos gerados do contrato com `openapi-typescript` 7.13 compilam com `tsc --strict`
(conferido em 2026-12-21, fora do repositório); os endpoints publicados respondem como o contrato
diz, conferido pelos testes de conformidade; as mudanças do contrato estão no changelog, com motivo,
endpoints afetados e o que muda para o Frontend.

Tempo de partida medido de novo, como pedia a [D-44](../architecture/architecture-decisions.md#d-44):
com o servidor ativo, os comandos levam ~1 s; sem ele, 5,9 s (`project list`) e 7,1 s (`status`).

**Critério ainda não atendido:** o marco da B4 na seção 3 fala em contrato estável, e ele continua
`0.2.0-draft`. Promover System, Session, Projects, Tasks e Events a estáveis (`1.0.0`, sem
`x-status: draft`) muda o compromisso de compatibilidade com o Frontend, então depende da decisão do
autor. A recomendação é promover depois que o Frontend validar esses endpoints contra o servidor
real, com a sessão de desenvolvimento.

Fica para depois:

- `docgen ui`, que emite o código de sessão e abre o navegador, e a GUI servida pelo Java (B9);
- a análise pelo servidor (feita na B7.3; o `init` continua só no processo);
- `POST /tasks`, `GET /agents` e os demais tipos de evento, que dependem dos agentes (B7);
- o cancelamento de uma etapa em andamento, o ator `AGENT`, o replanejamento depois de
  `RESUME_CONFLICT` e as aprovações de operação pela CLI (B7, herdados da B3);
- o atalho `docgen.cmd` no Windows (B10).

Testes: 381 no backend, 181 na API e 151 na CLI, sem falhas. Os 5 ignorados no backend são os
mesmos da B3 (dependem do sistema). Em relação à B3, entram 31 no backend, a API inteira e 30 na
CLI. Os da API e os do modo cliente sobem um servidor real numa porta livre; o modo cliente roda os
mesmos comandos nos dois modos e compara saída, erro e código de saída. O teste de fumaça do pacote
(app-image de Linux) cobre `serve`, o modo cliente e a parada por `SIGTERM`.

A primeira execução do CI no PR apontou três coisas, corrigidas na B4. O CodeQL marcou dois logs
que gravavam o método e o caminho da requisição como o cliente mandou: agora passam por
`LogValues`, que deixa só ASCII visível e corta em 200 caracteres. Marcou também uma soma sem
limite no cliente HTTP dos testes. E o teste que confere o endereço do servidor falhou no Ubuntu do
GitHub, que tem IPv6: lá o kernel mostra 127.0.0.1 como `::ffff:127.0.0.1`. O servidor estava certo;
o teste passou a aceitar as duas formas, e continua recusando um socket aberto em todas as
interfaces.

### B5 — Memory Engine

| Tarefa | Entrega |
|---|---|
| B5-T1 | SPI `MemoryProvider`; provedor interno no H2 (D-39). |
| B5-T2 | `MarkdownVaultProvider`: namespace `DocGen/`, frontmatter, escrita atômica, preservação de edições por hash. |
| B5-T3 | Índice lexical BM25 no H2 (D-41), atualização incremental. |
| B5-T4 | `docgen memory status`, `memory connect <vault>`, `memory disconnect`, `memory search "<termo>"`; endpoints Memory. |
| B5-T5 | Escrita controlada: notas propostas, aprovação, categorias automáticas configuráveis. |

**Testes:** vault temporário real (sem Obsidian), symlinks e caminhos fora do namespace, nota editada
pelo usuário, nomes Unicode e caminhos do Windows, busca com ranking esperado.

**Situação em 2026-12-21:** o modelo das notas, o frontmatter e a escrita controlada estão na
[D-45](../architecture/architecture-decisions.md#d-45).

| Tarefa | Situação |
|---|---|
| B5-T1 | **Feito.** Migração V7 (`memory_source`, `memory_note`, `memory_index_term`), SPI `MemoryProvider` e provedor interno. A memória funciona sem vault |
| B5-T2 | **Feito.** Vault por `connect`, `disconnect` e `sync`; escrita só em `DocGen/`, atômica e contra o hash da última versão lida; as propriedades que o usuário pôs no frontmatter sobrevivem; pastas fora de `DocGen/` só por opt-in e só leitura. Um vault inacessível não derruba a busca, que responde com a última leitura |
| B5-T3 | **Feito.** BM25 no H2, sem diferença de acento e maiúscula. A leitura do vault é incremental, por tamanho e data de modificação e depois por hash |
| B5-T4 | **Feito.** 11 operações em `/api/v1/memory` (contrato `0.3.0-draft`) e 11 comandos `docgen memory`, com a mesma resposta em processo e pelo servidor. O `status` do sistema mostra a memória |
| B5-T5 | **Feito, sem uso ainda.** Propostas, aprovação, recusa e categorias automáticas estão prontas e testadas, mas nenhum agente escreve na memória antes da B7 |

Fica para depois:

- a busca de notas parecidas antes de criar, prevista na arquitetura §7.3: hoje só o título igual na
  mesma categoria e projeto é recusado. Entra na B7, com o Memory Agent, que é quem cria notas sem o
  usuário olhar a lista antes;
- o hash de versão cobre só o texto da nota: duas mudanças de título ao mesmo tempo não são
  detectadas, e vale a última. Cobrir o título muda o significado de `contentHash` no contrato, então
  precisa ser combinado com o Frontend;
- eventos `memory.*` no SSE e a origem `TASK` das notas (B7);
- apagar notas, que precisa de um fluxo de confirmação próprio (D-45, item 8);
- a memória no contexto dos modelos (B7).

Testes: 476 no backend, 189 na API e 176 na CLI, sem falhas. Os 5 ignorados no backend são os
mesmos da B3. O vault dos testes é uma pasta real, com links simbólicos, arquivos mudados por fora,
nomes com acento e nomes reservados do Windows. O Obsidian em si não foi usado em nenhum teste.

Rodar o jar da CLI à mão, num contêiner sem locale, mostrou três falhas que os testes não
pegavam, corrigidas na B5: um texto com acento passado como argumento era gravado trocado, sem aviso;
`-o json` perdia os caracteres que o terminal não representa; e um único arquivo com acento no vault
derrubava todos os comandos de memória. Agora há um teste que roda a CLI num processo real sem locale,
e os testes no Linux rodam em UTF-8.

### B6 — Knowledge Engine

| Tarefa | Entrega |
|---|---|
| B6-T1 | Inventário incremental e detecção de módulos por manifesto. |
| B6-T2 | Grafo de dependências por manifesto; descoberta de documentação. |
| B6-T3 | `knowledge_snapshot` persistido; `docgen architecture` (determinístico + resumo opcional por IA). |
| B6-T4 | Fragmentação e recuperação de trechos com orçamento de contexto; endpoints Architecture. |

**Aceite:** nenhum trecho de arquivo ignorado ou sensível chega ao modelo (testes de regressão do
guardião reaproveitados).

**Situação em 2026-12-22:** o desenho está na [D-46](../architecture/architecture-decisions.md#d-46).

| Tarefa | Situação |
|---|---|
| B6-T1 | **Feito.** Um módulo por manifesto: Maven, Gradle, npm e Python. O inventário guarda tamanho e data de cada arquivo, e só o que mudou é relido |
| B6-T2 | **Feito.** Dependências internas e externas por módulo, tecnologias com a evidência, pontos de entrada e documentação classificada (README, ADR, contrato, guia...) |
| B6-T3 | **Feito.** Migração V8 (`knowledge_snapshot`) e `docgen architecture`, sem engine e sem modelo. `--summary` roda a análise do `docgen analyze` antes; `--dependencies` lista tudo o que os manifestos declaram |
| B6-T4 | **Feito.** Trechos por título (Markdown) ou por início de declaração, busca BM25 com orçamento em tokens, 3 operações na API (contrato `0.4.0-draft`) e `docgen project search`, com a mesma resposta em processo e pelo servidor |

O critério de aceite é conferido por `SnippetServiceTest`, com o guardião real sobre um repositório em
disco: arquivos ignorados pelo `.gitignore` ou por regra do projeto, `.env`, chaves, credenciais,
`node_modules`, binários, arquivos grandes demais e links para fora não aparecem em nenhuma busca, e um
segredo no meio de um arquivo permitido sai trocado e não pode ser achado pelo valor. Quem vai mandar
os trechos a um modelo são os agentes da B7; esse caminho ganha o próprio teste lá.

Fica para depois:

- os trechos no contexto dos agentes, e a análise iniciada pela API (feitos na B7);
- a engine receber os fatos do Java, para acabar com as duas tabelas de tecnologias (B8);
- só dependências declaradas: as transitivas exigiriam executar o build do projeto, o que a D-46
  descarta. Em Gradle, o que não é literal no script marca o módulo como `partial`;
- outros ecossistemas (Go, Rust, .NET, Ruby): as linguagens aparecem no mapa, os módulos não.

### B7 — Agent Engine

| Tarefa | Entrega |
|---|---|
| B7-T1 | SPI `AgentDefinition`, registro, `TaskContext`, `AgentModelGateway` (porta), ferramentas Java. |
| B7-T2 | Orchestrator determinístico ligando agentes à máquina de estados; limites de passos e iterações. |
| B7-T3 | Planner → `docgen plan "<pedido>"` (plano com riscos e critérios de aceitação). |
| B7-T4 | Executor com conjuntos de alterações (D-36) → `docgen execute <id>`. |
| B7-T5 | Comandos permitidos (D-35), se aprovado: `commands`, política, execução sem shell, auditoria. |
| B7-T6 | Reviewer (`docgen review <id>`), Debugger (`docgen debug <id>`), Documenter, Memory Agent. |
| B7-T7 | `docgen agent list`, `agent status`; endpoints Agents e Executions; eventos de atividade. |

A fase sai em três entregas, um PR cada, separadas pelo risco do que cada uma pode fazer
([D-47](../architecture/architecture-decisions.md#d-47)):

| Entrega | Tarefas | O que os agentes podem fazer |
|---|---|---|
| **B7.1** | T1, T2, T3 e, da T7, os agentes e as suas atividades | Só ler: arquivos permitidos, trechos e memória |
| **B7.2** | T4, T5 e, da T7, os endpoints de execuções | Propor alterações e comandos, aplicados só com aprovação |
| **B7.3** | T6 | Revisar, depurar, documentar e propor notas |

#### Estado da B7.1 (2026-12-22)

| Tarefa | Estado |
|---|---|
| B7-T1 | **Feito.** Pacote `agents`: definição e registro de agentes, 4 ferramentas de leitura, contexto com orçamento, porta para o modelo e a implementação sobre a engine (contrato 1.5) |
| B7-T2 | **Feito para o Planner.** Fila de uma tarefa por vez, cancelamento, interrupção, retomada e limite de passos. O limite de iterações de correção já existe na máquina de estados e passa a ser usado na B7.3 |
| B7-T3 | **Feito.** `docgen plan "<pedido>"`, em processo e pelo servidor; plano recusado é refeito com o comentário |
| B7-T7 | **Parte da B7.1 feita.** `agent list/status`, `POST /tasks`, `GET /agents`, `GET /tasks/{taskId}/activity` e os eventos `agent.activity` e `tool.result` (contrato `0.5.0-draft`) |

#### Estado da B7.2 (2026-12-22)

| Tarefa | Estado |
|---|---|
| B7-T2 | **Feito para o Executor.** Etapas, aprovações, verificações, retomada e replanejamento (`task resume --replan`) |
| B7-T4 | **Feito.** `docgen execute` e `docgen operation`: diff antes da escrita, uma aprovação por operação, remoção à parte, escrita tudo ou nada (contrato da engine 1.6) |
| B7-T5 | **Feito.** `docgen project command`: comandos declarados por projeto, desligados por padrão, sem shell, com auditoria |
| B7-T7 | **Feito.** Endpoints de execuções, operações e comandos (contrato `0.6.0-draft`) |

Decisões de detalhe: [D-48](../architecture/architecture-decisions.md#d-48). Controles conferidos um a
um: [modelo de ameaças, seção 7.1](../arquitetura/modelo-de-ameacas.md).

#### Estado da B7.3 (2026-12-22)

| Tarefa | Estado |
|---|---|
| B7-T6 Reviewer | **Feito.** Revisão ao fim de cada execução e `docgen review`, com veredito calculado pelo Java a partir dos achados |
| B7-T6 Debugger | **Feito.** Causa provável e correção proposta quando uma verificação falha, e `docgen debug`. Limite de 3 rodadas por padrão |
| B7-T6 Documenter | **Feito.** Uma etapa de documentação antes das verificações, só em arquivos de documentação |
| B7-T6 Memory Agent | **Feito.** Até 3 notas propostas por tarefa, depois de procurar notas parecidas, e um relatório da tarefa montado sem modelo |
| Itens herdados | **Feitos.** Análise iniciada pelo servidor, eventos `memory.*`, notas com origem `TASK` e a procura por notas parecidas |
| Contratos | API `0.7.0-draft` e engine 1.7, os dois compatíveis com os anteriores |

Decisões de detalhe: [D-49](../architecture/architecture-decisions.md#d-49). Controles conferidos um a
um: [modelo de ameaças, seção 7.2](../arquitetura/modelo-de-ameacas.md).

**Não medido:** a qualidade dos planos, das alterações, das revisões e das causas apontadas com um modelo
real. Os testes usam a engine de verdade com o provedor falso; a avaliação com modelos do Ollama é da B8.

**Testes:** fluxos completos com `FakeProvider` roteirizado, incluindo saídas inválidas, pedidos de
ferramenta proibidos, tentativa de injeção vinda de arquivo/memória, limite de iterações, cancelamento
no meio da execução e retomada.

### B8 — Serviços Python

**Em andamento, na B8.1.** O [plano de avaliação](b8-evaluation-plan.md) (D-50, aprovado em 2026-12-24) divide a
fase em três entregas: medir (B8.1), melhorar (B8.2) e expor modelos e configurações na API (B8.3). Os
critérios de cada uma estão na [seção 3](b8-evaluation-plan.md#3-entregas) do plano. O avaliador está pronto e
passou na F0, só com o provedor simulado ([resultados](b8-results.md)). As medições com modelos reais (F1 a F4)
ainda não começaram.

| Tarefa | Entrega |
|---|---|
| B8-T1 | Revisão das pipelines `/v1/agents/<papel>/step`, que nascem na B7 com cada agente (D-47): prompts ajustados com modelos reais. |
| B8-T2 | Contrato `engine-api` (versão MINOR ou `v2`) com exemplos testados nos dois lados. |
| B8-T3 | Timeouts, indisponibilidade e reinício revisados para sessões longas de agentes. |
| B8-T4 | Avaliação com modelos locais registrada em documento: tarefas certas, classe de cada modelo, hardware medido e tempos. A taxa de planos válidos, prevista antes, não mostra se a tarefa foi resolvida. |

### B9 — Integrações e B10 — Estabilização

- B9: `docgen ui` (servir a GUI empacotada, abrir o navegador com código de lançamento), testes
  ponta a ponta CLI ↔ servidor ↔ engine, vault real, Ollama real (marcados, manuais). A
  [análise da GUI Web](b9-web-gui-analysis.md) diz o que falta e o que o autor precisa decidir.
- B10: auditoria de segurança das novas fronteiras, empacotamento da CLI nos 3 SOs, remoção do
  desktop (D-28), documentação de usuário, `CHANGELOG`, versão 0.2.0.

## 5. Mapa dos comandos

| Comando | Fase | Base existente |
|---|---|---|
| `docgen --version`, `--help` | B2 | — |
| `docgen init` | B2 | `DataDirectory`, `DatabaseEncryption` |
| `docgen project add/list/inspect` | B2 | `ProjectService`, `FileGuardian` |
| `docgen status` | B2 | `EngineProcessManager`, `ModelService` |
| `docgen analyze` | B2 | `AnalysisService` |
| `docgen task list/show/history/cancel/resume` | B3 | `OperationState` e `InterruptedOperationsRecovery` (modelo) |
| `docgen plan show/approve/reject` | B3 | — |
| `docgen memory status/connect/disconnect/sync/search/list/show/add/edit/approve/reject` | B5 | — |
| `docgen architecture`, `docgen project search` | B6 | `AnalysisService` + snapshot novo |
| `docgen plan "<pedido>"` | B7 | — |
| `docgen execute/review/debug <id>` | B7 | `AuthorizedWriter`, `DocumentService` |
| `docgen agent list/status` | B7 | — |
| `docgen serve` | B4 | — |
| `docgen ui` | B9 | depende da GUI do Antigravity |

## 6. Primeiras tarefas após a aprovação

1. Registrar as decisões aprovadas e escrever os ADRs 0011–0013 (B1-T1).
2. Atualizar o modelo de ameaças com B7–B10 (B1-T3).
3. Publicar o rascunho do contrato (B1-T5), se o ajuste da seção 3 for aprovado.
4. Criar `docgen-cli` com `--version`/`--help` e os códigos de saída (B2-T1, B2-T3, B2-T4).
5. Bootstrap por modo, mantendo o desktop verde (B2-T2).
6. `docgen init`, `project add/list/inspect` e `status` (B2-T6 a B2-T8).
