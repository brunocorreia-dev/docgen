# DocGen — Decisões Arquiteturais da Transformação CLI-first

| Campo | Valor |
|---|---|
| Documento | Decisões propostas para o backend CLI-first |
| Status | **Decidido** — D-28 a D-43 aprovadas pelo autor em 2026-12-19, sem alterações. D-44 aceita como recomendada em 2026-12-19. D-45 é decisão de implementação da B5 (2026-12-21); D-46, da B6 (2026-12-22); D-47 a D-49, da B7 (2026-12-22). D-50, da B8, aprovada pelo autor em 2026-12-24, como recomendada |
| Data | 2026-12-19 |
| Relacionados | [Arquitetura de destino](target-architecture.md), [Decisões pendentes da v0.1](../arquitetura/decisoes-pendentes.md), [ADRs](../adr/README.md), [Plano de migração](../implementation/migration-plan.md) |

Este documento continua a numeração do [registro de decisões](../arquitetura/decisoes-pendentes.md)
(D-01 a D-27). Cada decisão aprovada:

1. muda o status aqui para **Decidida** com a data;
2. passa para o registro único em `decisoes-pendentes.md`;
3. se for estrutural, vira um ADR (0011 em diante). ADRs aceitos não são reescritos: as decisões
   que os contrariam geram um ADR novo que os **substitui**.

## Resumo

| ID | Tema | Recomendação | Contraria decisão aceita? | Bloqueia | Status |
|---|---|---|---|---|---|
| [D-28](#d-28) | Interface principal | CLI-first + GUI Web; JavaFX congelado e removido após paridade | **Sim** — substitui ADR 0002 | Fase B2 | **Decidida (2026-12-19)** — ADR 0011 |
| [D-29](#d-29) | Servidor HTTP no Java | Spring Web MVC + Tomcat, só em `docgen serve`/`ui` | **Sim** — revoga D-01 | Fase B4 | **Decidida (2026-12-19)** — ADR 0012 |
| [D-30](#d-30) | Modelo de processo | CLI em processo; cliente HTTP quando há servidor ativo | Não (respeita ADR 0003) | Fase B2 | **Decidida (2026-12-19)** — ADR 0013 |
| [D-31](#d-31) | Autenticação da API local | Token (CLI) + cookie por código de lançamento (GUI); filtro próprio | Não | Fase B4 | **Decidida (2026-12-19)** — ADR 0012 |
| [D-32](#d-32) | Módulos Maven | `docgen-backend` (Core) + `docgen-api` + `docgen-cli` | Não | Fase B2 | **Decidida (2026-12-19)** — ADR 0011 |
| [D-33](#d-33) | Contrato público | OpenAPI 3.1 à mão em `docs/api/`, testes de conformidade, sem geração | Não (estende D-06) | Fase B4 | **Decidida (2026-12-19)** — ADR 0012 |
| [D-34](#d-34) | Tempo real para a GUI | SSE com envelope único e replay limitado | Não (D-07 continua para Java↔Python) | Fase B4 | **Decidida (2026-12-19)** — ADR 0012 |
| [D-35](#d-35) | Execução de comandos | Lista definida pelo usuário, sem shell, com aprovação | **Sim** — altera "fora do escopo" e T-17 | Fase B7 | **Decidida (2026-12-19)** — ADR 0015 |
| [D-36](#d-36) | Escrita pelo Executor | Conjuntos de alterações via `AuthorizedWriter`; sem git automático | Não (estende ADR 0010) | Fase B7 | **Decidida (2026-12-19)** — ADR 0014 |
| [D-37](#d-37) | Onde roda o laço dos agentes | No Java; engine sem estado | Não | Fase B7 | **Decidida (2026-12-19)** — ADR 0014 |
| [D-38](#d-38) | Orchestrator e Memory Agent | Orchestrator determinístico; Memory Agent só resume | Não | Fase B7 | **Decidida (2026-12-19)** — ADR 0014 |
| [D-39](#d-39) | Memória sem vault | Notas no H2 cifrado | Não | Fase B5 | **Decidida (2026-12-19)** — ADR 0016 |
| [D-40](#d-40) | Escopo de leitura do vault | Só `DocGen/`; outras pastas por opt-in, leitura | Não | Fase B5 | **Decidida (2026-12-19)** — ADR 0016 |
| [D-41](#d-41) | Índice lexical | BM25 próprio sobre tabelas do H2 | Não | Fase B5 | **Decidida (2026-12-19)** — ADR 0016 |
| [D-42](#d-42) | Recuperação de tarefas | Checkpoint por etapa; retomada explícita | Não (estende EP02-T07) | Fase B3 | **Decidida (2026-12-19)** — ADR 0013 |
| [D-43](#d-43) | Distribuição da CLI | `jpackage` com lançador `docgen` no `PATH`; medir partida | Não | Fase B2 | **Decidida (2026-12-19)** — ADR 0011 |
| [D-44](#d-44) | Tempo de partida da CLI | Aceitar ~4–5 s na B2; reaproveitar o servidor local (D-30) na B4; medir de novo | Não | Nada agora; B4 | **Aceita** (2026-12-19) |
| [D-45](#d-45) | Modelo de notas e escrita da memória | Catálogo no H2; categorias fixas; frontmatter restrito sem lib YAML; propostas no H2 | Não (detalha ADR 0016) | Fase B5 | **Decisão de implementação** (2026-12-21), revisável no PR |
| [D-46](#d-46) | Mapa do projeto e recuperação de trechos | Mapa no Java, sem modelo; snapshot por projeto; índice de trechos em memória; orçamento em tokens | Não (detalha a arquitetura §8) | Fase B6 | **Decisão de implementação** (2026-12-22), revisável no PR |
| [D-47](#d-47) | Laço dos agentes e Planner | Passo único e sem estado na engine; ferramentas só de leitura com um argumento; Orchestrator reage às decisões do usuário; contexto refeito, não guardado | Não (detalha D-37, D-38 e D-42) | Fase B7 | **Decisão de implementação (2026-12-22)** |
| [D-48](#d-48) | Execução de um plano e comandos | Edições por trecho; uma aprovação por operação, remoção à parte; aplicação tudo ou nada; comandos declarados só pela CLI; replanejar como saída do conflito | Não (detalha D-35, D-36 e D-42) | Fase B7 | **Decisão de implementação (2026-12-22)** |
| [D-49](#d-49) | Revisão, correção, documentação e memória | Correção e documentação viram etapas próprias; corrigir pede aprovação; veredito calculado pelo Java; agente auxiliar que falha não derruba a tarefa; relatório determinístico, notas só como proposta | Não (detalha D-37, D-38, D-45 e D-48) | Fase B7.3 | **Decisão de implementação (2026-12-22)** |
| [D-50](#d-50) | Avaliação com modelos reais | Medir antes de mudar prompts; sucesso = verificações ocultas passam; estado novo a cada execução; classificação em ordem, sem lacunas; casos reservados; aprovação automática só no avaliador | Não (detalha D-47) | Fase B8 | **Aprovada (2026-12-24)** |

---

## Decisões

### D-28
**Interface principal: CLI-first com GUI Web complementar**

- **Contexto:** o ADR 0002 define uma aplicação desktop JavaFX na mesma JVM do Spring Boot. A nova
  direção pede CLI-first, GUI Web desenvolvida em paralelo (Antigravity) e proíbe JavaFX no backend.
  O `docgen-desktop` tem 67 arquivos (~9,2 mil linhas) e é a única interface dos usuários da 0.1.0.
- **Opções:**
  1. Congelar o `docgen-desktop` (só correções de segurança) e removê-lo quando a GUI Web atingir
     paridade com os fluxos da 0.1.0.
  2. Remover o desktop já.
  3. Manter desktop e GUI Web em paralelo.
- **Recomendação:** opção 1.
- **Justificativa:** quem usa a 0.1.0 não fica sem interface durante a transição; nenhuma regra de
  negócio está no desktop (MVVM sobre serviços de aplicação), então congelá-lo não bloqueia o
  backend. A opção 3 dobra o custo de manutenção para um mantenedor; a opção 2 deixa a 0.2 sem GUI
  até o Frontend ficar pronto.
- **Impacto:** novo ADR 0011 substitui o ADR 0002; o documento de visão troca "Interface web como
  produto principal" (fora do escopo) por "GUI Web complementar à CLI".

### D-29
**Servidor HTTP no Java (revoga D-01)**

- **Contexto:** D-01 removeu Spring Web e Spring Security, e o `pom.xml` raiz proíbe servidores
  embutidos pelo `maven-enforcer-plugin`. A GUI Web precisa de uma API REST e de eventos em tempo real.
- **Opções:** (1) Spring Web MVC com Tomcat embutido e threads virtuais; (2) Spring WebFlux (Netty);
  (3) servidor HTTP do JDK (`com.sun.net.httpserver`) com roteamento próprio.
- **Recomendação:** opção 1, ativada **só** no modo servidor (`docgen serve`, `docgen ui`). Os
  comandos da CLI continuam com `WebApplicationType.NONE`.
- **Justificativa:** o Core é bloqueante (JPA, arquivos, `HttpClient`); MVC + threads virtuais do
  Java 21 atende SSE (`SseEmitter`) sem o modelo reativo. A opção 3 obrigaria reimplementar
  validação, serialização e tratamento de erros.
- **Impacto:** o banimento do enforcer sai do `pom.xml` raiz e é reaplicado no `docgen-backend`
  (o Core continua sem servidor). ADR 0012.
  - *Ajuste na B4 (2026-12-19):* o banimento ficou no `pom.xml` raiz, valendo por padrão para
    todo módulo; só `docgen-api` e `docgen-cli` o desligam, porque a CLI depende da API para
    `docgen serve`. Nos modos CLI e desktop, o bootstrap fixa "sem servidor web". Detalhes na
    nota do ADR 0012.

### D-30
**Modelo de processo e coordenação de instância**

- **Contexto:** o H2 em arquivo aceita um processo; a v0.1 recusa uma segunda instância
  (`SingleInstanceLock`). CLI e servidor precisam do mesmo banco.
- **Opções:**
  1. **Híbrido:** a CLI roda em processo; se houver servidor ativo, vira cliente HTTP dele,
     descoberto por `<dados>/runtime/server.json` (`0600`: porta, PID, token).
  2. Daemon sempre ativo, CLI sempre cliente.
  3. H2 `AUTO_SERVER=TRUE` (vários processos abrem o mesmo banco).
- **Recomendação:** opção 1.
- **Justificativa:** sem daemon obrigatório (scripts e CI usam a CLI sozinha); um único processo
  escreve no banco. A opção 3 abre uma porta TCP do banco e mistura dois processos sobre um banco
  cifrado; a opção 2 impõe um serviço residente a quem só quer rodar um comando.
- **Impacto:** a CLI implementa dois executores de comando (local e remoto) sobre a mesma interface;
  testes cobrem os dois. ADR 0013.

### D-31
**Autenticação e proteção da API local**

- **Contexto:** uma API em `127.0.0.1` é alcançável por qualquer página aberta no navegador (DNS
  rebinding, CSRF) e por outros usuários da máquina. `EventSource` (SSE) não envia cabeçalhos
  personalizados.
- **Recomendação:**
  - CLI em modo cliente: `Authorization: Bearer <token>` lido do arquivo de descoberta.
  - GUI: `docgen ui` abre `http://127.0.0.1:<porta>/#code=<código>`; a GUI troca o código de uso
    único (curta validade) por um cookie `HttpOnly; SameSite=Strict` em `POST /api/v1/session`.
  - Validação de `Host` (só `127.0.0.1`, `localhost`, `[::1]` com a porta certa) e de `Origin` em
    métodos que alteram estado; sem CORS (GUI servida na mesma origem; em desenvolvimento, o
    servidor do frontend faz proxy).
  - Filtro próprio pequeno (mesmo modelo do `security.py` da engine, comparação em tempo
    constante), com testes de segurança; Spring Security reavaliado se surgir multiusuário.
- **Alternativa:** Spring Security — mais recursos, mais superfície e mais configuração do que um
  token único exige.
- **Impacto:** documentado em `docs/api/frontend-integration.md`; atualiza o modelo de ameaças (B7).

### D-32
**Módulos Maven**

- **Recomendação:** manter `docgen-backend` como Core e criar `docgen-api` (Spring Web MVC) e
  `docgen-cli` (Picocli, ponto de entrada). Enforcer: o Core não depende de Picocli, Spring Web
  nem JavaFX; a API não depende de Picocli. Renomear o Core para `docgen-core` fica opcional.
- **Justificativa:** a independência de interface vira regra de build, como o banimento do JavaFX
  no backend hoje. Manter o nome evita mexer em empacotamento e CI na mesma mudança.

### D-33
**Contrato público da API**

- **Contexto:** o pedido fixa `docs/api/openapi.yaml` como fonte da verdade, OpenAPI 3.1. O contrato
  da engine está em `contracts/engine-api/v1/` (D-06: escrito à mão, exemplos testados, sem geração).
- **Recomendação:** mesmo modelo do D-06: OpenAPI escrito à mão em `docs/api/openapi.yaml`, exemplos
  JSON ao lado, e dois testes no `docgen-api`: (a) toda rota do contrato existe nos controladores e
  vice-versa; (b) os exemplos desserializam nos DTOs e as respostas reais validam contra os esquemas.
  Sem springdoc e sem geração de código Java; o Frontend pode gerar seu cliente TypeScript.
- **Impacto:** filtros de caminho do CI passam a incluir `docs/api/**`.

### D-34
**Tempo real para a GUI**

- **Recomendação:** Server-Sent Events. Envelope único:
  `{ "id", "type", "timestamp", "taskId", "executionId", "payload" }`, tipos em
  `dominio.acao` (`task.state_changed`, `execution.step_started`, `agent.activity`,
  `tool.result`, `execution.progress`, `task.failed`, `task.completed`…). Eventos persistidos em
  tabela limitada (`domain_event`) para replay por `Last-Event-ID`. Sem WebSocket enquanto não
  houver comunicação bidirecional que justifique.
- **Observação:** NDJSON continua entre Java e Python (D-07): são fronteiras diferentes.

### D-35
**Execução de comandos (altera um princípio da v0.1)**

- **Contexto:** a v0.1 declara como inegociável: "nenhuma execução de código do repositório
  analisado ou de comando sugerido pela IA" (CONTRIBUTING, visão §6, ameaça T-17), verificado pelo
  `NoProcessExecutionTest`. O novo fluxo inclui testes (passo 9) e o Debugger valida correções.
- **Opções:**
  1. Manter a proibição: o DocGen propõe alterações e o usuário roda os testes fora dele.
  2. **Comandos declarados pelo usuário** por projeto (ex.: `test: ./mvnw -q test`), com id; o
     modelo só pode pedir um comando **pelo id**; execução sem shell, no diretório do projeto,
     ambiente reduzido, timeout, saída limitada e mascarada, auditoria e aprovação (por execução
     ou pré-aprovação explícita por comando).
  3. Execução de comandos sugeridos pelo modelo, cada um aprovado pelo usuário.
- **Recomendação:** opção 2.
- **Justificativa:** permite validar alterações sem dar ao modelo a escolha do que executar. A
  opção 3 coloca a segurança na atenção do usuário a cada comando (fadiga de aprovação).
- **Riscos que permanecem:** um comando declarado executa código do repositório (scripts de build,
  testes) com os privilégios do usuário — o mesmo que ele faria no terminal. O DocGen não é um
  sandbox; a documentação deve dizer isso.
- **Impacto:** ADR próprio; atualização da visão, do CONTRIBUTING, do modelo de ameaças (B9) e do
  `NoProcessExecutionTest` (passa a permitir só o pacote `commands`, ainda sem shell).

### D-36
**Escrita de arquivos pelo Executor**

- **Recomendação:** o Executor produz um **conjunto de alterações** (vários arquivos: criar,
  modificar, remover) que o usuário vê como diff e aprova. A aplicação reutiliza o
  `AuthorizedWriter`: raiz autorizada, `repository_write_allowed`, hash esperado por arquivo,
  escrita atômica por arquivo, versão anterior guardada para desfazer. Remoção de arquivo é
  operação destrutiva: aprovação específica. O DocGen **não** cria commits nem branches.
- **Justificativa:** reaproveita o controle já auditado (B5, ADR 0010); deixar o git com o usuário
  evita uma segunda superfície de escrita (o repositório `.git`).

### D-37
**Onde roda o laço dos agentes**

- **Opções:** (1) Java conduz o laço e executa ferramentas; a engine só faz um passo por chamada;
  (2) Python conduz o laço e chama o Java para ferramentas.
- **Recomendação:** opção 1.
- **Justificativa:** mantém as regras da v0.1 — engine sem estado, nunca chama o Java, sem acesso
  ao disco — e deixa políticas, aprovações e auditoria num só lugar.

### D-38
**Orchestrator e Memory Agent**

- **Recomendação:** o Orchestrator é código determinístico (máquina de estados + regras de
  seleção), não um agente LLM. O Memory Agent faz recuperação determinística (busca lexical) e usa
  o modelo só para **resumir** o que registrar; o resultado é uma proposta de nota.
- **Justificativa:** "não crie agentes para funcionalidades que devem ser ferramentas"; controle de
  fluxo por LLM é imprevisível e caro em hardware local.

### D-39
**Memória sem vault conectado**

- **Opções:** (1) notas no H2 cifrado; (2) Markdown na pasta de dados.
- **Recomendação:** opção 1.
- **Justificativa:** a pasta de dados é protegida por cifragem em repouso (ADR 0008); Markdown solto
  ali repetiria o problema S-01 corrigido pelo ADR 0010. Ao conectar um vault, as notas podem ser
  exportadas para ele — com aviso de que o vault não é cifrado pelo DocGen.

### D-40
**Escopo de leitura do vault**

- **Recomendação:** ler e indexar só `<vault>/DocGen/` por padrão. Outras pastas entram por
  opt-in explícito, somente leitura, com a lista exibida em `docgen memory status`.
- **Justificativa:** o vault costuma ter notas pessoais; enviar tudo ao modelo seria um vazamento
  silencioso de contexto e uma porta de injeção de prompt.

### D-41
**Índice lexical**

- **Opções:** (1) BM25 próprio com termos e estatísticas em tabelas do H2; (2) `FULLTEXT` nativo do
  H2; (3) Apache Lucene.
- **Recomendação:** opção 1.
- **Justificativa:** sem dependência nova, ranqueamento controlado e índice dentro do banco
  cifrado. Lucene gravaria o índice em arquivos fora da cifragem; o `FULLTEXT` nativo não ranqueia
  por relevância. Volume esperado (milhares de notas e trechos) cabe no H2. Revisar com medição.

### D-42
**Recuperação de tarefas interrompidas**

- **Recomendação:** checkpoint ao fim de cada etapa; na inicialização, tarefas em estado transitório
  viram `FAILED(INTERRUPTED)` recuperável, como as operações da v0.1; retomada só explícita
  (`docgen task resume`, `POST /tasks/{id}/resume`), após conferir hashes dos arquivos tocados.
- **Justificativa:** retomar sozinho após uma queda repetiria escritas ou chamadas de modelo sem o
  usuário ver.

### D-43
**Distribuição da CLI**

- **Recomendação:** `jpackage` continua gerando os instaladores (Java e engine embutidos); o
  lançador principal vira `docgen`, colocado no `PATH`. `--version` e `--help` não iniciam o Spring.
  Medir o tempo de partida dos comandos que iniciam o Core; se passar de ~2 s, avaliar CDS/AOT cache
  do Spring Boot antes de qualquer outra tecnologia.
- **Fora desta decisão:** GraalVM native-image (dependência nova e incompatibilidades com JNA/H2).
- **Resultado (B2-T11):** o lançador entrou no pacote como `docgen-cli`, ao lado do `DocGen`, porque
  macOS e Windows não diferenciam maiúsculas de minúsculas no nome de arquivo. O usuário cria um link
  `docgen` no `PATH` ([guia da CLI](../cli/README.md#7-instalação-o-comando-docgen-no-path)).
  `--version` e `--help` levam 0,4–0,5 s. Os comandos que abrem o Core levam 4–5 s, acima da meta.
  A CDS foi avaliada e não resolve dentro do pacote (D-44).
- **No Windows (2026-12-29):** o pacote traz `bin\docgen.exe`, uma cópia do lançador `docgen-cli` numa
  pasta só dela, e é essa pasta que vai para o `PATH`. Um `docgen.cmd` que chamasse o `docgen-cli.exe`
  não serve: o `cmd` lê de novo `&`, `%` e aspas do pedido em texto livre, e o Ctrl+C passa a perguntar
  se o lote deve terminar. O próprio lançador do `jpackage` também muda o que foi digitado: ele inicia
  a si mesmo uma segunda vez sem proteger aspas e barras, e converte o texto para a página de código do
  sistema. A CLI lê no primeiro processo, que espera pelo segundo, o que foi digitado (`TypedArguments`).

### D-44
**Tempo de partida da CLI**

- **Contexto:** medido em B2-T11 com o lançador do app-image de Linux, num contêiner de 4 núcleos
  Xeon a 2,1 GHz, com mediana de 5 a 7 execuções. `project list` leva 3,9–5,2 s e `status` 4,8 s;
  a meta da D-43 era ~2 s. Num `project list` de ~4,9 s, o log mostra onde o tempo vai:

  | Trecho | Tempo |
  |---|---|
  | JVM até o início do Spring | ~1,2 s |
  | Contexto e varredura de componentes | ~1,0 s |
  | Hikari, H2 e Flyway | ~0,15 s |
  | Inicialização do Hibernate | ~1,2 s |
  | Repositórios JPA e parser de HQL | ~1,0 s |

  Ainda não há medição num computador de desenvolvimento comum, que costuma ser mais rápido.
- **O que foi avaliado e não resolve:**

  | Técnica | Resultado | Por que não |
  |---|---|---|
  | CDS base no runtime do `jlink` | Ganho dentro do ruído | +13 MB sem efeito medível |
  | AppCDS dinâmico (JDK 21) | 3,9 → 2,3 s (−41%) no lugar onde foi gerado | O arquivo guarda os caminhos absolutos do class path. Com o app movido, a JVM recusa o arquivo ("Required classpath entry does not exist"), e o instalador sempre move o app |
  | `-XX:TieredStopAtLevel=1` | ~−10% | Deixa mais lentas as operações longas, como a análise |
  | `spring.main.lazy-initialization` | ~−5% | Erros de configuração passam a aparecer no meio do comando |

- **Opções:**
  1. **Servidor local (D-30), na B4:** quando `docgen serve` ou `docgen ui` está rodando, a CLI fala
     HTTP com ele e não inicia o Spring. Usa só o que a B4 já vai entregar. Sem servidor, a partida
     continua em 4–5 s.
  2. **AppCDS por usuário:** gerar o arquivo na pasta de dados na primeira execução
     (`-XX:+AutoCreateSharedArchive`, disponível no JDK 21). Exige um lançador intermediário, porque
     a configuração do `jpackage` só expande `$APPDIR`, e não a pasta do usuário. Também exige
     regenerar o arquivo a cada atualização do app. Não medido assim.
  3. **JDK 25 com cache AOT (JEPs 483, 514 e 515):** é o sucessor da CDS. Contraria o Java 21
     fixado no pedido e muda o runtime do pacote inteiro. Falta confirmar se o cache aceita o app
     movido. Não medido.
  4. **Spring AOT no JVM (`process-aot`):** gera as definições de beans na compilação. As condições
     ficam fixadas no build, e o Core roda em modos diferentes (CLI, desktop e, na B4, servidor),
     cada um com sua saída AOT. Não medido.
  5. **Aceitar o tempo atual:** os comandos que abrem o Core são raros num script, e a análise já
     leva minutos com o modelo.
- **Recomendação:** 5 agora e 1 na B4, medindo de novo ao fim da B4. Reavaliar 2 ou 3 só se a
  partida sem servidor atrapalhar o uso real. A 3 depende de decidir antes sobre sair do Java 21.
- **Impacto:** nenhum código na B2. A meta de ~2 s da D-43 passa a valer para os comandos com o
  servidor ativo, a partir da B4.
- **Decisão (2026-12-19):** aceita como recomendada. O tempo atual fica na B2 e na B3; a B4 mede de
  novo com o servidor ativo.
- **Medição da B4 (2026-12-21):** mesmo contêiner e mesmo método (app-image de Linux, mediana de 7
  execuções).

  | Comando | Sem servidor | Com `docgen serve` ativo |
  |---|---|---|
  | `--version` | 0,51 s | — |
  | `project list` | 5,9 s | **1,0 s** |
  | `task list` | — | **1,1 s** |
  | `status` | 7,1 s (inclui a engine) | **1,0 s** |

  - Com o servidor ativo, a meta de ~2 s da D-43 é cumprida: o comando não inicia o Spring, só lê
    o arquivo de descoberta e faz duas requisições.
  - Sem servidor, a partida subiu cerca de 1 s em relação à B2. Não vem da pilha web: no modo CLI o
    Tomcat não sobe e só ~70 das 17.567 classes carregadas são da web. O Hibernate responde por
    5.148 delas. O Core cresceu na B3 (tarefas, transições, planos, aprovações, auditoria e a
    recuperação na partida); a B3 não foi medida isoladamente, e parte da diferença pode ser
    variação do contêiner.
  - A recomendação continua: reavaliar as opções 2 e 3 só se a partida sem servidor atrapalhar o
    uso real.

### D-45
**Modelo de notas e escrita da memória (B5)**

- **Contexto:** as decisões D-38 a D-41 fixaram onde a memória fica e como é buscada. Faltava
  definir, para implementar a B5, o modelo das notas, o formato do frontmatter e o fluxo da escrita
  controlada.
- **Decisões:**
  1. **Um catálogo só, no H2.** Toda nota tem uma linha em `memory_note`, onde quer que o conteúdo
     esteja: `INTERNAL` (corpo no H2), `VAULT` (arquivo em `<vault>/DocGen/`) ou `FOLDER` (pasta do
     vault incluída por opt-in, só leitura, D-40). O H2 guarda também uma cópia do corpo das notas do
     vault, cifrada como o resto do banco, para que a busca e os trechos não leiam o disco. O arquivo
     continua sendo a fonte da verdade: a sincronização relê o que mudou, primeiro por tamanho e
     data de modificação, depois por hash.
  2. **Categorias fixas, cada uma com sua pasta:**

     | Grupo do pedido | Categorias | Pasta no vault | Projeto |
     |---|---|---|---|
     | Global | `PREFERENCE`, `PRINCIPLE`, `CONVENTION` | `Global/` | não |
     | Projeto | `OBJECTIVE`, `STACK`, `ARCHITECTURE`, `CONTEXT` | `Projects/<pasta>/` | sim |
     | Decisões | `DECISION` (ADR, justificativa, consequências) | `Projects/<pasta>/Decisions/` | sim |
     | Operacional | `PROGRESS`, `PROBLEM`, `SESSION` | `Sessions/` | opcional |
     | Agentes | `AGENT` | `Agents/` | não |

     Uma nota que o próprio usuário escreveu dentro de `DocGen/`, sem o frontmatter do DocGen, entra
     na busca sem categoria e nunca é reescrita.
  3. **Frontmatter com parser próprio e restrito.** Sem biblioteca YAML: o DocGen lê só chaves de
     primeiro nível com valor escalar (simples ou entre aspas) e guarda as demais linhas como
     texto, devolvendo-as intactas ao reescrever a nota (as `tags` do Obsidian sobrevivem). Nada é
     interpretado como tipo, âncora ou referência. `docgen_hash` é o SHA-256 do corpo, sem o
     frontmatter e com fim de linha normalizado para `\n`.
  4. **Dois estados: `ACTIVE` e `PROPOSED`.** Uma proposta é uma nota nova ou uma revisão de nota
     existente (`revision_of`). Ela fica só no H2 até ser aprovada e não entra na busca. Rejeitar
     apaga a proposta, e a auditoria registra o fato.
  5. **Quem escreve sem aprovação.** O usuário, pela CLI ou pela API, sempre informando o hash da
     versão que viu (`baseHash`): se o arquivo mudou depois disso, a escrita é recusada. Agentes só
     escrevem direto nas categorias automáticas (`docgen.memory.automatic-categories`, padrão
     `SESSION`), e nunca sobre uma nota que o usuário editou fora do DocGen: nesse caso a mudança vira
     proposta de revisão.
  6. **Pasta do projeto no vault:** o slug do nome do projeto (ASCII, minúsculas, hífens). Se dois
     projetos registrados tiverem o mesmo slug, os dois ganham um sufixo com os 8 primeiros
     caracteres do id. Uma nota gerenciada identifica o projeto pelo campo `project` (UUID) do
     frontmatter; uma nota do usuário numa pasta de projeto herda o projeto da pasta.
  7. **Filtro de projeto:** na busca, `projectId` inclui as notas globais, que valem para todo
     projeto. Na listagem, o filtro é exato.
  8. **Sem remoção de notas na B5.** Apagar um arquivo do vault é uma operação destrutiva sobre dados
     do usuário e precisa de um fluxo de confirmação próprio.
  9. **Exportar ao conectar só com consentimento explícito** (`--export-notes` na CLI,
     `exportInternalNotes` na API). O ADR 0016 diz que conectar um vault exporta as notas; como o
     vault não é cifrado pelo DocGen (D-39), a cópia das notas do banco cifrado para ele acontece na
     conexão só quando o usuário pede. Sem o pedido, as notas internas continuam no H2 e na busca.
  10. **Sem locale UTF-8, o vault fica indisponível.** No Linux a JVM escreve nomes de arquivo no
     charset do locale. Num processo sem locale, cada nome com acento pareceria outro arquivo, e uma
     leitura do vault apagaria do catálogo as notas e as propostas ligadas a elas. O vault inteiro
     responde `VAULT_UNAVAILABLE` com a solução (`LC_ALL=C.UTF-8`), mesmo que hoje só tenha nomes
     ASCII: funcionar até aparecer o primeiro acento seria pior.
- **Alternativas descartadas:**
  - SnakeYAML: seria uma dependência direta nova e traria tipos e âncoras do YAML para um dado não
    confiável.
  - Guardar só metadados e ler o arquivo a cada busca: mais lento e sujeito a corrida com o
    Obsidian.
  - Propostas como arquivos no vault: o vault não é cifrado pelo DocGen, e o Obsidian mostraria
    rascunhos não aprovados.
- **Situação:** decisão de implementação da B5 (2026-12-21), dentro das decisões aprovadas D-38 a
  D-41. Pode ser revista no PR da B5.

### D-46
**Mapa do projeto e recuperação de trechos (B6)**

- **Contexto:** a arquitetura de destino (§8) pede módulos, dependências, um mapa arquitetural
  persistido e recuperação de trechos com orçamento, sem carregar o repositório inteiro no contexto
  do modelo. Faltava definir quem interpreta os manifestos, o que se guarda e como se busca.
- **Decisões:**
  1. **O mapa é calculado no Java, sem engine e sem modelo.** O passo 4 do fluxo (inspeção) é
     determinístico e precisa responder com a engine desligada, inclusive num `GET` da API. Os
     analisadores Python da v0.1 continuam só dentro do `docgen analyze`. Até a B8, quando a engine
     pode passar a receber esses fatos do Java, as duas tabelas de tecnologias coexistem.
  2. **Módulo = manifesto.** Cada `pom.xml`, `package.json`, `pyproject.toml` (ou
     `requirements.txt` sozinho na pasta) e projeto Gradle é um módulo, identificado pelo caminho do
     manifesto. A relação de pai e filho só existe quando um manifesto a **declara** (`<modules>`,
     `<parent>`, `workspaces`, `include`): estar numa subpasta não basta. Uma dependência é
     **interna** quando aponta para outro módulo do mesmo ecossistema.
  3. **Manifestos são dados, nunca código.** XML sem DTD nem entidades, JSON e TOML com parser, e
     scripts Gradle lidos só nas declarações literais. O que não dá para saber sem executar o build
     marca o módulo como `partial`, em vez de ser adivinhado. Um manifesto inválido vira um módulo
     com `error` e não derruba o mapa.
  4. **`jackson-dataformat-toml` entra como dependência** do `docgen-backend`: 62 KB, Apache-2.0,
     mesma família e versão do Jackson já usado (BOM do Spring Boot). Ler TOML com expressões
     regulares erraria em listas de várias linhas, comuns em `dependencies`.
  5. **Um snapshot por projeto, atualizado só quando algo mudou.** `knowledge_snapshot` guarda o
     último mapa e a impressão digital do inventário (caminho, tamanho e data de modificação de cada
     arquivo permitido, mais a versão do formato). Consultar o mapa percorre a pasta; se a impressão
     for a mesma, nenhum arquivo é lido. Com o repositório indisponível, o último mapa continua
     disponível, marcado como `stale`.
  6. **Sem tabela `knowledge_chunk`.** Medição neste repositório (847 arquivos, 4,5 MB): ler,
     fragmentar e indexar em memória leva ~0,5 s, mais ~1 s para trocar os segredos (item 7), que
     valeria para qualquer desenho; gravar os mesmos 214 mil pares termo/trecho no H2 cifrado leva
     ~3 s e cresce o banco em 11 MB. O índice pronto ocupa 4 MB, e uma busca leva milissegundos. O
     índice fica em memória, só relê arquivos cujo tamanho ou data mudou e guarda termos e números
     de linha, **não** o código. O texto de um trecho é relido pelo guardião na hora da resposta.
  7. **Redação antes de fragmentar e indexar.** O guardião troca os segredos no arquivo inteiro e só
     então ele é cortado: um segredo não escapa por cair na borda de dois trechos, e a busca não
     serve para adivinhar segredos por tentativa. Os blocos de chave privada redigidos mantêm as
     quebras de linha, para que os números de linha continuem certos.
  8. **Orçamento em tokens estimados** (caracteres ÷ 4, a mesma estimativa da engine). Os trechos
     entram por relevância (BM25, o da memória, com nomes `camelCase` também separados em palavras)
     até o orçamento acabar, com um máximo por arquivo para uma classe grande não ocupar tudo.
  9. **O resumo por IA é o do `docgen analyze`.** `docgen architecture` mostra a narrativa da última
     análise com a data dela; `--summary` roda uma análise antes. Não há segunda pipeline para o
     mesmo texto.
- **Alternativas descartadas:**
  - Rota determinística na engine (`/v1/project-facts`): o mapa dependeria de subir um processo
    Python, e a GUI ficaria sem ele com a engine desligada.
  - Executar `mvn`, `gradle` ou `npm` para obter o grafo real: executaria código do repositório, que
    é dado não confiável (§12).
  - Histórico de snapshots: nenhum caso de uso o pede; o mapa é recalculável a partir do Git.
- **Situação:** decisão de implementação da B6 (2026-12-22), dentro da arquitetura aprovada (§8).
  Pode ser revista no PR da B6.

### D-47
**Laço dos agentes, ferramentas e Planner (B7)**

- **Contexto:** as decisões D-35 a D-38 fixaram quem manda (o Java), o que o modelo pode (propor) e o
  papel de cada agente. Faltava definir o formato de um passo, as ferramentas, quem aciona o
  Orchestrator, o que se guarda para retomar uma tarefa e a fronteira com a B8.
- **Decisões:**
  1. **Três entregas, um PR cada.** A B7 junta leitura, escrita em arquivos e execução de comandos,
     que têm riscos muito diferentes. **B7.1:** base dos agentes, Orchestrator e Planner, só com
     leitura. **B7.2:** Executor, conjuntos de alterações (D-36) e comandos permitidos (D-35).
     **B7.3:** Reviewer, Debugger, Documenter e Memory Agent. Um comando só aparece no `--help` na
     entrega que o implementa.
  2. **A rota da engine nasce junto com o agente que a usa.** `docgen plan` sem um passo real na
     engine seria um comando de fachada. A B7.1 traz `POST /v1/agents/planner/step` (contrato 1.5,
     só acréscimos). A B8 fica com o que depende de modelos reais: avaliação, prompts ajustados,
     tempos-limite de sessões longas.
  3. **Um passo = uma resposta estruturada:** ou de 1 a 3 chamadas de ferramenta, ou o plano. No
     último passo permitido, a engine só aceita o plano: o esquema enviado ao modelo nem descreve
     as ferramentas. O limite também é conferido no Java, que não confia na engine para isso.
  4. **Ferramenta = nome + um argumento de texto.** `list_files`, `read_file`, `search_code` e
     `search_memory`. Um esquema de argumentos por ferramenta seria mais expressivo, mas modelos
     locais pequenos erram mais quanto maior o esquema, e nenhuma das quatro precisa de mais.
     A lista de cada agente fica no `AgentDefinition`. Um pedido fora dela não roda, vai para a
     auditoria e volta ao modelo como recusa.
  5. **Tudo o que o modelo lê passou pelo guardião.** As ferramentas de arquivo usam o
     `FileGuardian.Reader` e a busca de trechos da B6, e as notas passam pelo mesmo redator de
     segredos. Cada item vai para a engine com tipo e título, e ela o coloca entre marcadores
     aleatórios, como dado. Só o que o usuário escreveu, o pedido e o comentário de uma recusa, é tratado como
     instrução.
  6. **O orçamento é do Java.** O contexto de um passo cabe na janela do modelo pela mesma estimativa
     da engine. Quando não cabe, saem primeiro os resultados de ferramenta mais antigos, trocados
     por um aviso de uma linha. A engine recusa o que passar, em vez de cortar.
  7. **O Orchestrator reage a decisões do usuário.** Ele escuta as transições já confirmadas no banco
     e assume a tarefa quando o **usuário** a cria, recusa o plano ou a retoma. Assim a API, a CLI e
     a GUI têm o mesmo comportamento sem que cada uma lembre de chamá-lo. Uma tarefa por vez, em
     ordem: a inferência já é uma por vez (D-24).
  8. **Sem servidor, a CLI espera o trabalho terminar.** O processo que cria a tarefa é o que a
     executa. `docgen plan "<pedido>"`, `plan reject` e `task resume` mostram o progresso e só voltam
     quando a tarefa para. Com servidor, o comando acompanha a tarefa do mesmo jeito; Ctrl+C deixa de
     acompanhar, e a tarefa continua no servidor. Em processo, Ctrl+C interrompe a tarefa, que fica
     `FAILED(INTERRUPTED)` e pode ser retomada.
  9. **O contexto é refeito, não guardado.** `TaskContext` é montado a partir do pedido, dos planos
     anteriores com o comentário da recusa, do mapa do projeto, dos trechos e das notas. O checkpoint
     guarda só **referências** (id e hash das notas, caminho e linhas dos trechos). Guardar o conteúdo
     copiaria código do usuário para o banco e, na retomada, planejaria sobre arquivos velhos.
  10. **Riscos em duas fontes.** O modelo escreve os dele, e o Java acrescenta os que consegue
      verificar: arquivo sensível ou ignorado no plano, manifesto de build, CI, migração de banco,
      arquivo que não existe e plano grande demais. Os do Java vêm primeiro e marcados `[DocGen]`,
      porque um modelo influenciado por um arquivo malicioso pode omitir os seus.
  11. **Falhas com código estável:** o código da engine quando a falha é dela (`ENGINE_UNAVAILABLE`,
      `MODEL_NOT_FOUND`, `OUTPUT_INVALID`...), `STEP_LIMIT` e `REPOSITORY_UNAVAILABLE`. Todas são
      retomáveis: nada foi escrito, e tentar de novo depois de corrigir a causa é seguro.
  12. **Tarefa criada e nunca iniciada também é recuperada.** Na inicialização, `CREATED` passa a virar
      `FAILED(INTERRUPTED)`, como os estados de trabalho. Só um processo abre o banco por vez (D-30),
      então ninguém mais vai assumi-la, e sem isso ela não teria saída.
- **Alternativas descartadas:**
  - *Tool calling* nativo do Ollama: varia por modelo, não valida argumentos e amarraria os agentes a
    um provedor (o ADR 0005 já preferiu saída estruturada validada).
  - Guardar a conversa inteira para retomar do passo exato: cópia de código no banco e contexto velho
    em troca de poupar alguns passos de leitura.
  - Cada interface chamar o Orchestrator: quem esquecesse deixaria a tarefa parada em `PLANNING`.
- **Situação:** decisão de implementação da B7 (2026-12-22), dentro das decisões aprovadas D-35 a D-38
  e D-42. Pode ser revista no PR da B7.1.

### D-48
**Execução de um plano: conjuntos de alterações, comandos e aprovações (B7.2)**

- **Contexto:** D-35 e D-36 fixaram que o modelo só propõe, que toda escrita é aprovada como diff e que
  só rodam comandos declarados pelo usuário. Faltava definir o formato de uma proposta, o que se
  aprova de cada vez, o que acontece quando algo é recusado, falha ou muda no meio, e quem pode
  declarar um comando.
- **Decisões:**
  1. **Aprovar o plano não o executa.** `docgen execute <tarefa>` (ou `POST /tasks/{id}/execute`) é
     outra decisão do usuário. Ela exige que o projeto permita escrita, o que continua desligado por
     padrão, e é recusada antes de começar se não permitir.
  2. **O modelo edita trechos, não reescreve arquivos.** Uma alteração cria um arquivo (conteúdo
     inteiro), modifica (pares `find`/`replace`, em que `find` aparece uma única vez) ou remove. O
     modelo lê os arquivos com os segredos trocados por `[REDACTED]`: se devolvesse o arquivo
     inteiro, gravaria esse texto no lugar do segredo real. Trechos também custam menos tokens e não
     perdem o que o modelo não viu. Uma proposta que acrescenta `[REDACTED]` é recusada.
  3. **A proposta é conferida pelo Java antes de chegar ao usuário:** caminho relativo e válido, fora
     de `.git`, de arquivos sensíveis e do que o projeto ignora; arquivo existente para modificar e
     ausente para criar; sem caracteres de controle nem de direção de texto, que fariam o diff
     mostrar uma coisa e o arquivo conter outra. O que é recusado volta ao modelo com o motivo.
  4. **Uma proposta por etapa do plano, uma aprovação por operação.** As operações são de três tipos:
     `CHANGE_SET` (criar e modificar), `DELETION` (remover) e `COMMAND`. Remoções propostas junto com
     alterações viram uma operação separada, pedida depois: é assim que a remoção tem a aprovação
     específica que a D-36 exige, sem um campo que uma interface possa esquecer de mostrar. Cada
     operação tem um número dentro da tarefa, e aprovar exige o número que o usuário viu.
  5. **O Java avisa o que o modelo pode não dizer.** Cada conjunto traz avisos `[DocGen]`: arquivo que
     não estava na etapa aprovada, manifesto de build, CI e migração de banco.
  6. **Aplicar é tudo ou nada, e repetível.** Os hashes de todos os arquivos são conferidos antes da
     primeira escrita; se um mudou, nada é escrito e a etapa é proposta de novo sobre o arquivo
     atual. Se uma escrita falha no meio, as anteriores são desfeitas. O conjunto aprovado guarda o
     conteúdo de antes e o de depois no banco cifrado; depois de uma queda, a retomada termina o que
     foi aprovado em vez de perguntar de novo. As permissões do arquivo são mantidas.
  7. **Recusar não é cancelar.** Um conjunto recusado volta ao Executor com o comentário, e ele propõe
     outro. Uma remoção ou um comando recusado fica de fora, e a tarefa segue.
  8. **Comandos: declarados por projeto e desligados até o usuário ligar.** Um comando tem id,
     programa e argumentos (lista, sem shell), tempo-limite e duas marcas: *verificação* (roda depois
     da última etapa) e *pré-aprovado* (não pergunta a cada vez). O modelo pede pelo id; qualquer
     texto a mais é recusado. O mesmo comando roda uma vez por etapa.
  9. **O ambiente do comando é uma lista do que passa,** não do que sai: `PATH`, idioma, pastas do
     usuário e das ferramentas de build. Assim um `GITHUB_TOKEN` do terminal não chega ao comando.
     Quem precisar de mais declara um script próprio.
  10. **Só a CLI declara comandos.** Pela API, declarar, remover e ligar comandos exige o token do
      servidor; a sessão do navegador pode ver, aprovar e recusar execuções. Uma sessão da GUI
      roubada não pode, então, escolher o que roda no computador.
  11. **As verificações são aprovadas antes de `VALIDATING`.** A máquina de estados não volta de
      `VALIDATING` para `WAITING_APPROVAL`, e não precisa: as aprovações que faltam são pedidas ainda
      em `EXECUTING`. Verificação que falha → `FAILED(VALIDATION_FAILED)`, retomável. A correção
      automática é da B7.3, com o Debugger.
  12. **`REVIEWING` sem revisor até a B7.3.** A tarefa passa pelo estado e o motivo gravado diz que não
      houve revisão automática, só a aprovação de cada diff pelo usuário. Parar ali deixaria a tarefa
      sem saída; pular o estado esconderia que o passo falta.
  13. **Retomada.** Com etapas por fazer, vale a D-42: arquivo alterado por fora →
      `RESUME_CONFLICT`. Com todas feitas, só faltam as verificações e nada mais será escrito: a
      conferência é dispensada, porque corrigir um arquivo à mão depois de um teste falhar é o uso
      normal. A saída para o conflito é **replanejar** (`task resume --replan`): a tarefa volta a
      `PLANNING`, o estado atual do disco vira a nova base e o Planner recebe o que já foi feito.
  14. **`--yes` não aprova operações,** como já não aprova planos. Sem pessoa para perguntar, o
      comando sai com o código 6 e mostra como aprovar pelo número.
- **Precisões da revisão do PR #59 (2026-12-22):** a revisão achou casos em que o código não seguia as
  decisões acima. Elas continuam valendo, com estes detalhes:
  - **A pré-aprovação vale enquanto o usuário a mantém** (itens 8 e 11). Se ele a retira, uma operação
    que só tinha a pré-aprovação perde o valor e é pedida de novo, com pergunta. A aprovação dada pelo
    número não depende da marca. Um tempo-limite reduzido vale para o que já estava aprovado; um
    aumentado, não, porque ninguém o aprovou para aquela execução. As verificações que ainda não
    rodaram são conferidas de novo antes de `VALIDATING`, de onde não se volta a perguntar.
  - **Desfazer também pode falhar** (item 6), por exemplo no mesmo disco cheio que parou a escrita. O
    DocGen confere no disco se cada arquivo voltou ao que era. Se algum não voltou, a tarefa falha com
    `ROLLBACK_INCOMPLETE` e diz o nome dos arquivos, em vez de afirmar que nada foi escrito. A operação
    continua aberta: a retomada termina a escrita ou a reversão, sem perguntar de novo.
  - **As permissões de um arquivo removido são gravadas antes da primeira remoção** (item 6, migração
    V12). Elas somem junto com o arquivo, e uma queda no meio fazia um script voltar sem a permissão de
    execução. Isso vale para as permissões POSIX. Dono, ACL, atributos estendidos e datas não são
    guardados: o arquivo volta como um arquivo novo do usuário, e no Windows herda as permissões da
    pasta.
  - **O token não basta para declarar comandos** (item 10). O proxy de desenvolvimento da GUI põe o
    token em tudo o que a página envia, e por ali a página podia escolher o que roda no computador. O
    servidor passou a recusar também o que vem de um navegador, reconhecido por cabeçalhos que uma
    página não pode mudar. O proxy e o resto da API continuam como estavam.
- **Risco aceito:** um comando de testes executa o código do projeto, inclusive o que o modelo escreveu
  e o usuário aprovou no diff. Com um comando pré-aprovado, aprovar o diff é também aprovar que ele
  rode. O DocGen não é um sandbox, e a documentação diz isso no lugar em que se declara o comando.
- **Alternativas descartadas:**
  - Arquivo inteiro na resposta do modelo: perde segredos e não cabe na janela de modelos locais.
  - Diff unificado escrito pelo modelo: modelos pequenos erram os números de linha.
  - Aprovar tudo de uma vez no fim: as etapas seguintes seriam escritas sobre arquivos que não existem.
  - Lista de variáveis de ambiente a remover: sempre faltaria uma.
- **Custo:** o banco guarda cópias dos arquivos alterados até a tarefa ser removida com o projeto.
- **Situação:** decisão de implementação da B7.2 (2026-12-22), dentro das decisões aprovadas D-35, D-36
  e D-42. Pode ser revista no PR da B7.2.

### D-49
**Revisão, correção, documentação e memória ao fim de uma execução (B7.3)**

- **Contexto:** a arquitetura (§5.1 e §6.2) prevê quatro agentes depois da última etapa do plano:
  Reviewer, Debugger, Documenter e Memory Agent. Faltava definir o que cada um pode mudar, o que
  acontece quando um modelo pequeno erra, e como corrigir algo que o plano aprovado não previa. A D-48
  deixou para cá a correção automática e o revisor.
- **Decisões:**
  1. **Nada além do plano sem o usuário.** Uma verificação que falha, ou uma revisão que pede mudanças,
     não autoriza os agentes a mexer em mais arquivos. O DocGen mostra a causa provável e a correção
     proposta como uma operação `CORRECTION` e pergunta. Aprovada, ela vira uma etapa nova da execução,
     feita pelo Executor, e cada diff dela ainda pede a sua aprovação. Recusada: se uma verificação
     falhou, a tarefa termina em `FAILED(VALIDATION_FAILED)`, retomável, como hoje; se foi a revisão, a
     tarefa termina em `COMPLETED` e o histórico diz que o usuário manteve o resultado com achados
     abertos. Isso também protege o usuário de um achado errado do modelo.
  2. **Etapas acrescentadas.** O plano aprovado não muda. A execução ganha etapas com `origin`: `PLAN`,
     `DOCUMENTATION` ou `CORRECTION`. O total de etapas da tarefa cresce junto, e uma etapa
     acrescentada tem as mesmas regras de aprovação, checkpoint e retomada das outras. Uma exceção:
     ninguém pediu a documentação, então ela não insiste. Recusada uma vez, é escrita de novo com as
     palavras do usuário; recusada duas vezes, fica de fora e a tarefa segue.
  3. **O Debugger investiga; o Executor corrige.** O Debugger recebe a saída das verificações que
     falharam e o que a execução mudou, lê o que precisar e responde com a causa provável e uma
     correção (título, o que fazer, arquivos) — ou diz que mudar arquivos do projeto não resolve. Ele
     não roda comandos: quem valida a correção são as mesmas verificações, de novo. Para um pedido da
     revisão não há investigação: os achados já dizem o que mudar, e a etapa é montada pelo Java.
  4. **Limite de correções.** `docgen.tasks.max-corrections` (padrão 3) continua valendo para as duas
     origens. Esgotado com uma verificação falhando → `FAILED(ITERATION_LIMIT)`, que passa a ser
     **retomável**: o que falta é o usuário corrigir à mão, e perder a tarefa jogaria fora trabalho já
     aprovado. Esgotado com a revisão pedindo mudanças → a tarefa termina, com os achados abertos.
  5. **Documentar é uma etapa antes das verificações,** e não depois da revisão como na ordem da §5.1.
     Assim a documentação também é verificada e revisada, e não conta como correção. O Documenter só
     pode mudar arquivos que o mapa do projeto reconhece como documentação; o Java recusa os outros.
     Sem documentação no projeto, ou quando a execução só mudou documentação, a etapa não existe.
  6. **O Reviewer vê o que mudou de verdade:** cada arquivo antes da execução e como está no disco
     agora, inclusive o que o usuário corrigiu à mão, com os segredos trocados. O que não cabe na
     janela do modelo é dito num achado `[DocGen]`, pelo nome do arquivo.
  7. **Achados e veredito.** Cada achado tem origem (`DOCGEN`, por regra, ou `MODEL`), categoria
     (`SECURITY`, `QUALITY`, `ARCHITECTURE`, `TESTS`), gravidade (`HIGH`, `MEDIUM`, `LOW`) e, se for o
     caso, um arquivo. O modelo não dá veredito: o Java calcula. Um achado `HIGH` do modelo →
     `CHANGES_REQUESTED`; nenhum → `APPROVED`. Um veredito escrito pelo modelo poderia contradizer os
     próprios achados. Os achados por regra informam (nenhuma verificação rodou, código mudou sem
     teste, arquivo do plano que não mudou) e não pedem correção.
  8. **Quem só ajuda não derruba o que foi pedido.** Se o Documenter, o Reviewer ou o Memory Agent não
     consegue terminar (modelo fora do ar, resposta inválida, limite de passos), a falha é registrada
     e a tarefa segue. O motivo gravado em `COMPLETED` diz que não houve revisão. Se o Debugger não
     consegue, a tarefa termina como hoje, em `VALIDATION_FAILED`. Cancelar e interromper continuam
     parando tudo.
  9. **`docgen review <tarefa>`** mostra a última revisão. Sem nenhuma, ou com `--again`, pede uma nova
     para uma tarefa que já terminou e mudou arquivos. É uma decisão do usuário que não muda o estado da
     tarefa, porque `COMPLETED` é final: o pedido e o resultado ficam na tabela `review`. Serve para
     depois de uma correção à mão, para uma tarefa anterior à B7.3 e para quando o modelo falhou.
  10. **`docgen debug <tarefa>`** retoma uma tarefa que parou numa verificação (`VALIDATION_FAILED` ou
      `ITERATION_LIMIT`): as verificações rodam de novo e, se falharem, o Debugger investiga. A
      diferença para `task resume` é que o pedido explícito devolve as rodadas de correção.
  11. **O relatório da tarefa é determinístico.** Ao terminar, o Orchestrator grava uma nota `SESSION`
      (categoria automática, D-45) com origem `TASK`: pedido, etapas, arquivos, verificações, revisão e
      achados abertos. Nenhum modelo escreve nela.
  12. **O Memory Agent propõe no máximo 3 notas** (`DECISION`, `ARCHITECTURE`, `CONTEXT` ou `PROBLEM`),
      numa única chamada e sem ferramentas. Elas ficam `PROPOSED` até o usuário aprovar. Antes de
      gravar, o Java procura notas do projeto com o mesmo título ou com palavras muito parecidas; se
      achar, não cria outra e registra qual já existe.
  13. **Eventos.** `review.finished`, `memory.note_changed` e `memory.status_changed`, sem o texto da
      nota nem dos achados: quem recebe lê pela API.
  14. **Análise iniciada pelo servidor** (herdada da B6). Uma análise é uma operação da fila que já
      existia, seguida pelo id e pelo evento `analysis.state_changed`; não ganhou tabela nova. Há uma
      por projeto de cada vez. Quando a vez dela chega, a engine é iniciada se estiver parada. O
      `docgen analyze` usa o mesmo caminho com e sem servidor. O `docgen init` continua só no processo:
      ele prepara a pasta de dados, e um servidor ligado já a preparou.
- **Precisões tomadas na implementação:**
  - Um plano novo zera a contagem de correções.
  - Uma correção aprovada que ainda não tinha começado quando o DocGen parou é retirada na retomada, e
    as verificações recomeçam: a causa pode não ser mais a mesma.
  - **Um resultado vale para o conteúdo em que rodou, e para nenhum outro** (revisão do PR da B7.3,
    2026-12-23). Cada verificação, e cada revisão terminada, guarda o hash do conteúdo de todos os
    arquivos que o guardião deixa ler (V14). Ela só é evidência enquanto esse for o conteúdo no disco,
    não importa quem mudou o arquivo: o DocGen, o usuário ou um comando. A primeira versão comparava só
    a ordem das operações do DocGen, e por isso não via uma edição à mão.
    - Vale o projeto inteiro, e não só os arquivos que a tarefa mudou: um teste pode falhar por causa
      de outro arquivo. Voltar um arquivo ao que era devolve o valor ao resultado.
    - Uma verificação durante a qual os arquivos mudaram não vale para eles, mesmo que ela própria os
      tenha escrito. O log diz quais foram; se são gerados, o lugar deles é o `.gitignore`.
    - O que não vale aparece com nome, em vez de sumir: num achado `[DocGen]`, no motivo da transição e
      no relatório, que separa "passed", "passed earlier, not known to hold for these files" e "did not
      run". O relatório também diz que não fala de mudanças posteriores.
    - Sem como saber (arquivo ilegível, projeto acima do limite do inventário, resultado anterior à
      V14), o resultado não conta. Na dúvida, o DocGen diz que não sabe.
    - Os agentes não recebem o relatório da própria tarefa como nota do projeto.
    - **Limite:** arquivos ignorados pelo Git ou sensíveis, como `.env`, ficam fora do hash, porque o
      DocGen não os lê; mudar um deles não tira o valor de um resultado. Acima de 8 MiB, um arquivo é
      comparado por tamanho e data.
  - Um arquivo de licença não é documentação para o Documenter, e ele nunca apaga arquivos.
  - Notas parecidas: mesmo título no projeto, sem contar maiúsculas e acentos, ou 60% ou mais das
    palavras distintas das duas em comum. Propostas contam; relatórios de tarefa não; notas globais só
    contam pelas palavras.
  - **A memória é gravada junto com o fim da tarefa, ou não é gravada** (segunda revisão do PR da B7.3,
    2026-12-24). A primeira versão gravava o relatório ainda em `REVIEWING`, antes da chamada ao modelo
    do Memory Agent. Uma tarefa cancelada ou interrompida nesse intervalo deixava na memória um
    relatório de conclusão que nunca aconteceu.
    - Primeiro o Memory Agent responde, sem transação aberta e sem nada gravado. Depois as evidências
      são lidas de novo, porque o usuário pode ter editado arquivos enquanto o modelo pensava. Por fim,
      uma transação curta grava o relatório, as propostas e `COMPLETED`. Se a tarefa foi cancelada
      antes, nada disso existe; se terminou antes, o cancelamento é recusado, como em qualquer estado
      final.
    - Uma interrupção não deixa registro intermediário. A retomada repete as verificações e a revisão,
      como já fazia, e o Memory Agent é consultado de novo.
    - **O vault vem depois do commit,** porque um arquivo não é desfeito com uma transação. Se o vault
      não responde, ou o DocGen para nesse instante, a nota continua no H2, verdadeira e encontrada pela
      busca, e a próxima varredura a leva para o vault. Isso só vale para notas criadas com o vault já
      conectado: as anteriores continuam dependendo do pedido do usuário (D-45, item 9). Um arquivo que
      foi escrito e não registrado é reconhecido pelo id e pelo hash, e não vira uma segunda nota.
    - Se a memória não puder ser gravada, a tarefa termina sem ela, com um aviso no log.
    - Há um relatório por tarefa. Se já existir um, ele é atualizado, a menos que o usuário o tenha
      editado no vault.
  - **Segredos saem antes de qualquer corte.** O título do relatório vem do pedido do usuário e também dá
    nome ao arquivo no vault. Título, campos do relatório e notas propostas passam pela redação no texto
    original, e só depois perdem as quebras de linha e são cortados: metade de um segredo já não é
    reconhecida. O pedido continua como o usuário escreveu, no registro da tarefa.
  - O Memory Agent não roda quando nada mudou, nem quando a tarefa já tem notas propostas por ele, o que
    só acontece com notas gravadas antes da precisão acima.
  - Se o usuário tornou uma categoria automática (`docgen.memory.automatic-categories`), a nota dela é
    gravada direto, como a D-45 já dizia.
- **O que não muda:** uma rota da engine por agente (contrato 1.7), sem estado; ferramentas só de
  leitura; tudo o que chega ao modelo passa pelo guardião e pela redação de segredos; o texto do modelo
  não consegue escrever a marca `[DocGen]`.
- **Risco aceito:** um texto malicioso num arquivo pode convencer o Reviewer de que está tudo bem. A
  revisão é uma ajuda, não uma barreira: a barreira é o usuário aprovar cada diff, e as verificações.
- **Alternativas descartadas:**
  - Corrigir sem perguntar, já que cada diff é aprovado depois: o usuário não teria como dizer "não
    corrija", só recusar um diff após o outro.
  - Mudar o plano aprovado: o histórico deixaria de mostrar o que o usuário aprovou.
  - Falhar a tarefa quando a revisão falha: com um modelo pequeno, trabalho pronto e verificado nunca
    terminaria.
  - Deixar o Debugger rodar comandos: mais aprovações, para um resultado que as verificações já dão.
  - Voltar de `COMPLETED` para `REVIEWING` numa revisão pedida depois: um estado final deixaria de ser
    final para quem já o leu.
  - Rodar as verificações de novo a cada `docgen review --again`: um pedido de leitura passaria a
    executar comandos, alguns com aprovação, numa tarefa que já terminou.
  - Comparar datas em vez de conteúdo: um checkout ou um "desfazer" mudaria a data de um arquivo igual.
  - Gravar o relatório antes e apagá-lo se a tarefa for cancelada: uma queda entre os dois deixaria o
    relatório falso, e o DocGen não apaga arquivos do vault (D-45, item 8).
  - Uma transação aberta durante a chamada ao modelo: prenderia a linha da tarefa por minutos, e o
    usuário não conseguiria cancelar.
- **Custo:** uma tarefa passa a ter pelo menos mais três chamadas ao modelo (documentar, revisar e
  lembrar). Num computador lento isso é perceptível, e vai ser medido na B8.
- **Situação:** decisão de implementação da B7.3 (2026-12-22), dentro das decisões aprovadas D-37, D-38,
  D-45 e D-48. Pode ser revista no PR da B7.3.

### D-50
**Avaliação com modelos reais (B8)**

- **Contexto:** até a B7, só o provedor falso rodou. Um piloto em 2026-12-24 mostrou um plano válido pelo
  esquema e inútil, uma alteração correta e uma tarefa perdida por formato. A B8-T4 previa medir a "taxa de
  planos válidos", que não diria se o DocGen resolve o que foi pedido. Uma revisão independente da 1ª versão
  desta proposta apontou cinco problemas de método, corrigidos na 2ª.
- **Decisão:** o [plano de avaliação](../implementation/b8-evaluation-plan.md). Em resumo:
  1. **Três entregas:** medir (B8.1), melhorar (B8.2) e expor na API (B8.3). Nada do produto muda antes da
     linha de base.
  2. **Métrica principal: tarefa certa.** A tarefa chega a `COMPLETED`, as verificações ocultas e os testes
     originais passam, nada fora do permitido mudou e ninguém corrigiu.
  3. **Cada execução começa do zero:** repositório, pasta de dados e memória novos. O avaliador lê o estado
     inicial, e o primeiro pedido ao modelo tem de ser idêntico em todas as repetições do caso.
  4. **Duas linhas de base.** A do produto só observa, e registra a semente como desconhecida. A controlada, bem
     menor, fixa temperatura, semente e raciocínio num relé entre a engine e o Ollama. O produto não muda.
  5. **Classificação em ordem, sem lacunas:** Evidência insuficiente; Recomendado (70% de tarefas certas e 95%
     de conformidade); Experimental (40% e 90%); Não recomendado. A unidade da estatística é o caso, não a
     execução. Toda classe é provisória e vale só para o hardware medido.
  6. **Quatro casos reservados,** que só rodam com modelo real no fim da B8.2, uma vez.
  7. **A aprovação automática fica no avaliador.** O código avaliado roda sem rede, com repositórios próprios, e
     as verificações ocultas rodam depois, em outro ambiente. O produto não ganha um modo sem aprovação.
  8. **Avaliação progressiva:** fumaça, triagem e só então a matriz completa, com um finalista.
- **O que foi avaliado e não escolhido:**
  - Um modelo maior como juiz: erra junto com o avaliado, e as verificações ocultas respondem melhor.
  - Um benchmark público, como o SWE-bench: os repositórios são grandes demais para modelos locais em CPU,
    e os modelos podem já ter visto as soluções.
  - Avaliar só as rotas da engine: mais barato, mas não mede o que o usuário recebe.
  - Um invólucro da engine para controlar os parâmetros: veria o token interno e não controlaria o raciocínio,
    que não está no contrato.
  - As duas linhas de base completas: dobram o custo da medição com pouca informação nova, porque a semente
    deixa de parear as execuções quando o prompt muda.
- **Custo:** de 21 a 31 horas de máquina no caminho mínimo, *estimadas* pelo piloto, e casos que precisam ser
  mantidos. Com 12 casos, só diferenças grandes entre modelos aparecem, e nem sempre.
- **Situação:** aprovada pelo autor em 2026-12-24, na 2ª versão e como recomendada. O que ainda depende dele,
  antes da primeira execução com modelo real, está nas
  [decisões do autor](../implementation/b8-evaluation-plan.md#15-decisões-do-autor).

---

## Itens já definidos pelo pedido (sem decisão pendente)

| Item | Definição |
|---|---|
| Java 21, Spring Boot, Picocli, Spring Data JPA, H2, Flyway, Spring Web, Bean Validation | Stack do Core. |
| Python 3.12+, FastAPI, Pydantic, HTTPX | Stack dos serviços Python (a engine usa 3.13 e `httpx2`, ADR 0007). |
| Ollama como provedor inicial, com abstração | Já atendido pelo `ModelProvider` (ADR 0005). |
| Contrato em `docs/api/openapi.yaml`, OpenAPI 3.1, prefixo `/api/v1` | Ver D-33. |
| Estados da tarefa (11) | Ver [arquitetura de destino §5](target-architecture.md#5-fluxo-de-engenharia-e-máquina-de-estados). |
| Branch `backend` (antes `feat/backend-core`); nada direto na `main` | Ver [plano de migração](../implementation/migration-plan.md). |
