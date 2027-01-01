# DocGen — Decisões Pendentes

| Campo | Valor |
|---|---|
| Status | **Em andamento** — D-01, D-02, D-04 a D-12, D-18 e D-20 decididas em 2026-12-10; D-26 e D-27 em 2026-12-17; D-28 a D-43 em 2026-12-19 (D-01 revogada por D-29); demais aguardam decisão do autor |
| Relacionados | [Arquitetura geral](arquitetura-geral.md), [ADRs](../adr/README.md), [Plano de implementação](../planejamento/plano-de-implementacao.md) |

Este é o registro único de decisões ainda não tomadas. Os demais documentos citam estes
IDs em vez de assumir uma resposta. Quando uma decisão for aprovada:

1. o status aqui muda para **Decidido** com a data;
2. se for estrutural, vira um ADR (ou atualiza um existente);
3. os documentos que citam o ID são revisados.

> **Transformação CLI-first:** as decisões D-28 a D-43 foram aprovadas em 2026-12-19. O contexto,
> as opções e a justificativa de cada uma estão em
> [architecture-decisions.md](../architecture/architecture-decisions.md); o resumo está na tabela abaixo.

Legenda de **Bloqueia**: a primeira fase/tarefa que não pode começar sem a decisão.
Legenda de **Status**: *Aberta* (aguarda decisão) ou *Decidida* (data e resultado na seção do item).

## Resumo

| ID | Tema | Recomendação | Bloqueia | Altera o documento mestre? | Status |
|---|---|---|---|---|---|
| [D-01](#d-01) | Servidor HTTP no Java | Sem servidor web; JDK HttpClient; sem Spring Security por ora | F02 | **Sim** (remove Spring Web/Security do início) | **Revogada (2026-12-19)** por [D-29](../architecture/architecture-decisions.md#d-29) — [ADR 0012](../adr/0012-api-rest-local.md) |
| [D-02](#d-02) | Licença | Apache-2.0 | Publicação / F01-T04 | Não | **Decidida (2026-12-10)** |
| [D-03](#d-03) | Escopo do MVP | M1, M2 (parcial), M5 (README/ARCHITECTURE), M6 sem ferramentas, M7 básico | Priorização do backlog | Não | Aberta |
| [D-04](#d-04) | Ajustes na ordem das fases | Esqueleto ponta a ponta + spike de empacotamento antecipados | F02 | **Sim** (reordena tarefas) | **Decidida (2026-12-10)** |
| [D-05](#d-05) | Quem lê os arquivos do repositório | Somente o Java; engine recebe conteúdo filtrado | F04 (contrato) | Não (interpreta 4.1/4.2) | **Decidida (2026-12-10)** |
| [D-06](#d-06) | Fonte da verdade do contrato | OpenAPI 3.1 escrito à mão + exemplos; sem geração de código | F01-T07 | Não | **Decidida (2026-12-10)** |
| [D-07](#d-07) | Formato de streaming | NDJSON | F01-T07 | Não | **Decidida (2026-12-10)** |
| [D-08](#d-08) | Gerenciador de ambiente Python | uv | F04 | Não | **Decidida (2026-12-10)** |
| [D-09](#d-09) | Empacotamento da engine | PyInstaller (validar em spike) | Spike F02/F04 | Não | **Decidida (2026-12-10)** |
| [D-10](#d-10) | JavaFX no runtime distribuído | OpenJFX via Maven + jlink/jpackage | F02 | Não | **Decidida (2026-12-10)** |
| [D-11](#d-11) | Versões fixadas | Fixar no início da fase correspondente | F02 / F04 | Não | **Decidida (2026-12-10)** |
| [D-12](#d-12) | Coordenadas Maven e pacote base | `io.github.brunocorreiadev` / `io.github.brunocorreiadev.docgen` | F02 | Não | **Decidida (2026-12-10)** |
| [D-13](#d-13) | Renderização de Markdown e diagramas | Markdown seguro sem recursos remotos; diagramas em Mermaid | F06 | Não | Aberta — opção (a) adotada provisoriamente no PR #21 |
| [D-14](#d-14) | Interpretação de `.gitignore` | JGit (apenas regras de ignore) | F05 (inventário) | Não | Aberta — recomendação adotada provisoriamente no PR #21 |
| [D-15](#d-15) | Detecção de hardware | OSHI no Java; VRAM como melhor esforço | F05/M7 | Não | Aberta — recomendação adotada provisoriamente no PR #21 |
| [D-16](#d-16) | Catálogo de modelos | Catálogo curado e versionado no repositório | M7 recomendações | Não | Aberta |
| [D-17](#d-17) | Instalação do Ollama | Detectar e orientar; não embutir | F05 | Não | Aberta — recomendação adotada provisoriamente no PR #21 |
| [D-18](#d-18) | Idiomas | Código em inglês; docs pt-BR + README em inglês; UI com i18n | F01-T05 | Não | **Decidida (2026-12-10)** |
| [D-19](#d-19) | Fonte da verdade de artefatos editáveis | Banco + pasta de dados; repositório só via exportação autorizada | F03 (modelo) | Não | Aberta — recomendação adotada provisoriamente no PR #21 |
| [D-20](#d-20) | Ferramentas de qualidade | Definir em F01-T05 | F02 | Não | **Decidida (2026-12-10)** |
| [D-21](#d-21) | Testes de interface | E2E pela camada de serviço; UI com TestFX após spike | F06 | Não | Aberta — recomendação adotada provisoriamente no PR #21 |
| [D-22](#d-22) | Assinatura de instaladores | Adiar; distribuir sem assinatura com instruções | F08 | Não | Aberta — sem assinatura, com checksums, adotado provisoriamente no PR #21 |
| [D-23](#d-23) | Ollama fora de loopback | Não permitir na v1 | F05 | Não | Aberta — recomendação adotada provisoriamente no PR #21 |
| [D-24](#d-24) | Concorrência de inferência | Uma inferência por vez (fila) | F05 | Não | Aberta — recomendação adotada provisoriamente no PR #21 |
| [D-25](#d-25) | Versão do Python da engine | Migrar de 3.13 para 3.14 | Nada (pode ser feita a qualquer momento) | Não | Aberta |
| [D-26](#d-26) | Cofre de chaves no macOS e no Linux | Keychain e Secret Service guardando uma chave que cifra a chave do banco; arquivo só sem cofre | Nada (pode ser feita a qualquer momento) | Não | **Decidida (2026-12-17)** — [ADR 0009](../adr/0009-cofre-de-chaves-macos-linux.md) |
| [D-27](#d-27) | Cópia do arquivo substituído | Guardar como versão do documento, no banco cifrado; exportação sem cópia | Nada | Não | **Decidida (2026-12-17)** — [ADR 0010](../adr/0010-arquivo-substituido-como-versao.md) |
| [D-28](../architecture/architecture-decisions.md#d-28) | Interface principal | CLI-first + GUI Web; JavaFX congelado e removido após paridade | Fase B2 | **Sim** (substitui ADR 0002) | **Decidida (2026-12-19)** — [ADR 0011](../adr/0011-plataforma-cli-first-com-gui-web.md) |
| [D-29](../architecture/architecture-decisions.md#d-29) | Servidor HTTP no Java | Spring Web MVC + Tomcat, só em `docgen serve`/`ui` | Fase B4 | **Sim** (revoga D-01) | **Decidida (2026-12-19)** — [ADR 0012](../adr/0012-api-rest-local.md) |
| [D-30](../architecture/architecture-decisions.md#d-30) | Modelo de processo | CLI em processo; cliente HTTP quando há servidor ativo | Fase B2 | Não | **Decidida (2026-12-19)** — [ADR 0013](../adr/0013-modelo-de-processo-cli-e-servidor.md) |
| [D-31](../architecture/architecture-decisions.md#d-31) | Autenticação da API local | Token (CLI) + cookie por código de lançamento (GUI); filtro próprio | Fase B4 | Não | **Decidida (2026-12-19)** — [ADR 0012](../adr/0012-api-rest-local.md) |
| [D-32](../architecture/architecture-decisions.md#d-32) | Módulos Maven | `docgen-backend` (Core) + `docgen-api` + `docgen-cli` | Fase B2 | Não | **Decidida (2026-12-19)** — [ADR 0011](../adr/0011-plataforma-cli-first-com-gui-web.md) |
| [D-33](../architecture/architecture-decisions.md#d-33) | Contrato público da API | OpenAPI 3.1 à mão em `docs/api/`, testes de conformidade | Fase B4 | Não | **Decidida (2026-12-19)** — [ADR 0012](../adr/0012-api-rest-local.md) |
| [D-34](../architecture/architecture-decisions.md#d-34) | Tempo real para a GUI | SSE com envelope único e replay limitado | Fase B4 | Não | **Decidida (2026-12-19)** — [ADR 0012](../adr/0012-api-rest-local.md) |
| [D-35](../architecture/architecture-decisions.md#d-35) | Execução de comandos | Lista definida pelo usuário, sem shell, com aprovação | Fase B7 | **Sim** (altera T-17 e o fora do escopo) | **Decidida (2026-12-19)** — [ADR 0015](../adr/0015-execucao-de-comandos-permitidos.md) |
| [D-36](../architecture/architecture-decisions.md#d-36) | Escrita pelo Executor | Conjuntos de alterações via `AuthorizedWriter`; sem git automático | Fase B7 | Não | **Decidida (2026-12-19)** — [ADR 0014](../adr/0014-agent-engine-no-java.md) |
| [D-37](../architecture/architecture-decisions.md#d-37) | Laço dos agentes | No Java; engine sem estado | Fase B7 | Não | **Decidida (2026-12-19)** — [ADR 0014](../adr/0014-agent-engine-no-java.md) |
| [D-38](../architecture/architecture-decisions.md#d-38) | Orchestrator e Memory Agent | Orchestrator determinístico; Memory Agent só resume | Fase B7 | Não | **Decidida (2026-12-19)** — [ADR 0014](../adr/0014-agent-engine-no-java.md) |
| [D-39](../architecture/architecture-decisions.md#d-39) | Memória sem vault | Notas no H2 cifrado | Fase B5 | Não | **Decidida (2026-12-19)** — [ADR 0016](../adr/0016-memory-engine-markdown-e-bm25.md) |
| [D-40](../architecture/architecture-decisions.md#d-40) | Escopo de leitura do vault | Só `DocGen/`; outras pastas por opt-in, leitura | Fase B5 | Não | **Decidida (2026-12-19)** — [ADR 0016](../adr/0016-memory-engine-markdown-e-bm25.md) |
| [D-41](../architecture/architecture-decisions.md#d-41) | Índice lexical | BM25 próprio sobre tabelas do H2 | Fase B5 | Não | **Decidida (2026-12-19)** — [ADR 0016](../adr/0016-memory-engine-markdown-e-bm25.md) |
| [D-42](../architecture/architecture-decisions.md#d-42) | Recuperação de tarefas | Checkpoint por etapa; retomada explícita | Fase B3 | Não | **Decidida (2026-12-19)** — [ADR 0013](../adr/0013-modelo-de-processo-cli-e-servidor.md) |
| [D-43](../architecture/architecture-decisions.md#d-43) | Distribuição da CLI | `jpackage` com lançador `docgen` no `PATH`; medir partida | Fase B2 | Não | **Decidida (2026-12-19)** — [ADR 0011](../adr/0011-plataforma-cli-first-com-gui-web.md) |

---

## Decisões

### D-01
**Servidor HTTP no Java (Spring Web e Spring Security)**

- **Status:** **Decidida em 2026-12-10** pelo autor — recomendação (opção 2) aprovada sem alterações.
  Registrada no [ADR 0002](../adr/0002-desktop-javafx-com-spring-boot.md), decisão 5.
  **Revogada em 2026-12-19** por [D-29](../architecture/architecture-decisions.md#d-29)
  ([ADR 0012](../adr/0012-api-rest-local.md)): a GUI Web passou a ser um consumidor real da API.

- **Contexto:** o documento mestre lista Spring Web, Spring Security "quando aplicável" e uma
  "API interna". Interface e backend estão na mesma JVM; a comunicação com a engine é sempre
  iniciada pelo Java.
- **Opções:**
  1. Spring Web com servidor embutido (Tomcat) e API REST local protegida por Spring Security.
  2. Spring Boot sem servidor web; serviços de aplicação como API interna em processo;
     `java.net.http.HttpClient` (JDK) como cliente da engine.
- **Recomendação:** opção 2.
- **Justificativa:** nenhum fluxo previsto precisa que o Java aceite conexões. Uma porta a
  menos é uma superfície de ataque a menos, e um componente de segurança inteiro (Spring
  Security) deixa de ser necessário. O `HttpClient` do JDK suporta streaming linha a linha
  sem dependência extra. A opção 1 pode ser adotada depois, com ADR, se surgir um consumidor
  externo real.
- **Impacto se aprovada:** remove Spring Web e Spring Security da Fase 02; ADR 0002 é
  atualizado.

### D-02
**Licença**

- **Status:** **Decidida em 2026-12-10** pelo autor — Apache-2.0. Texto oficial em [`LICENSE`](../../LICENSE).

- **Opções:** Apache-2.0 (permissiva, com concessão explícita de patentes); MIT (permissiva,
  mínima); GPL-3.0 (copyleft: derivados precisam permanecer abertos).
- **Recomendação:** Apache-2.0.
- **Justificativa:** permite adoção ampla, inclui concessão de patentes e é compatível com as
  dependências previstas (OpenJFX GPLv2 + Classpath Exception, H2 MPL-2.0/EPL-1.0, Spring
  Apache-2.0, FastAPI MIT, Ollama MIT — este não é distribuído). Escolha GPL-3.0 se a
  prioridade for impedir forks fechados.
- **Observação:** a decisão é sua; a compatibilidade de licenças de cada nova dependência deve
  ser verificada no momento de adicioná-la.

### D-03
**Escopo do MVP (v0.1)**

- **Recomendação:** M1 Workspace completo; M2 inventário + linguagens + tecnologias +
  dependências + relatório narrativo; M5 README.md e ARCHITECTURE.md com versionamento e
  escrita autorizada; M6 chat com contexto do projeto, streaming e cancelamento, **sem**
  ferramentas e sem anexos; M7 status, modelos instalados, hardware, download com
  consentimento, remoção, teste. Pós-MVP: M3 (v0.2), M4 e ADRs (v0.3), chat com ferramentas,
  anexos, recomendações de modelo.
- **Justificativa:** entregar um fluxo completo e útil (projeto → análise → documento revisado
  → instalador) antes de ampliar. Requisitos e planejamento arquitetural reaproveitam toda a
  fundação do MVP.

### D-04
**Ajustes na ordem das fases**

- **Status:** **Decidida em 2026-12-10** pelo autor — recomendação aprovada sem alterações (itens 1, 2 e 3).
  Incorporada ao [plano de implementação](../planejamento/plano-de-implementacao.md) e ao [backlog](../planejamento/backlog.md).

- **Contexto:** na ordem do documento mestre, a primeira integração real Java ↔ Python ↔ UI
  acontece na Fase 06 e o empacotamento só na Fase 08. Empacotar Python + JavaFX para três SOs
  é a parte com maior chance de forçar mudanças de arquitetura — descobrir isso no fim é caro.
- **Recomendação (mantém as oito fases e seus objetivos):**
  1. **Spike de empacotamento** na Fase 02 (Java/JavaFX via jpackage) e na Fase 04 (engine
     "hello" empacotada e iniciada pelo Java instalado) nos três SOs, via CI.
  2. **Esqueleto ponta a ponta** ao fim da Fase 04: um botão na UI → backend → engine →
     `FakeProvider` → resposta exibida.
  3. **Segurança contínua:** cada fase entrega seus controles e testes de segurança; a Fase 07
     vira auditoria e correção, não o momento em que a segurança é implementada.
- **Impacto:** acrescenta tarefas às fases 02 e 04; não muda a sequência geral.

### D-05
**Quem lê os arquivos do repositório do usuário**

- **Status:** **Decidida em 2026-12-10** pelo autor — opção 1: só o Java lê o disco; a engine
  recebe conteúdo já filtrado e não tem acesso ao sistema de arquivos do usuário.

- **Contexto:** o documento mestre dá ao Java o "gerenciamento de arquivos e diretórios" e ao
  Python o "processamento de arquivos" e a "análise de código". Se os dois lerem o disco, as
  regras de segurança (exclusões, limites, symlinks, segredos) ficam duplicadas e podem
  divergir.
- **Opções:**
  1. Java lê, filtra e envia o conteúdo (pacote de contexto); a engine não acessa o disco.
  2. Java envia caminhos autorizados; a engine lê e revalida.
- **Recomendação:** opção 1.
- **Justificativa:** um único ponto de controle; a engine fica sem capacidade de ler o que o
  Java não autorizou; o usuário vê exatamente o que foi enviado. Custo: payload maior,
  controlado por limites de tamanho. Anexos seguem a mesma regra (Java envia os bytes).

### D-06
**Fonte da verdade do contrato Java ↔ Python**

- **Status:** **Decidida em 2026-12-10** pelo autor — recomendação aprovada: OpenAPI 3.1 escrito à mão em `contracts/` como fonte da verdade, exemplos testados nos dois lados, sem geração de código.

- **Opções:** (1) OpenAPI escrito à mão em `contracts/` (contract-first); (2) OpenAPI gerado
  pelo FastAPI e Java gerado a partir dele.
- **Recomendação:** opção 1, sem geração de código. Exemplos JSON em `contracts/.../examples/`
  são testados nos dois lados; um teste Python compara o OpenAPI gerado pelo FastAPI com o
  contrato para detectar divergência.
- **Justificativa:** o contrato pertence aos dois lados, não à implementação de um deles;
  geradores adicionam dependência de build e código difícil de revisar.

### D-07
**Formato de streaming**

- **Status:** **Decidida em 2026-12-10** pelo autor — recomendação aprovada: streaming em NDJSON.

- **Opções:** NDJSON (um JSON por linha em resposta HTTP chunked); Server-Sent Events.
- **Recomendação:** NDJSON — mesmo formato usado pela API do Ollama, leitura trivial com
  `HttpResponse.BodyHandlers.ofLines()` no Java, sem biblioteca extra.

### D-08
**Gerenciador de ambiente e dependências Python**

- **Status:** **Decidida em 2026-12-10** pelo autor — uv, com `uv.lock` versionado.

- **Opções:** uv; pip + pip-tools; Poetry.
- **Recomendação:** uv — lockfile multiplataforma, gerenciamento da versão do Python e
  velocidade. Alternativa conservadora: pip-tools com hashes.

### D-09
**Empacotamento da engine Python**

- **Status:** **Decidida em 2026-12-10** pelo autor — PyInstaller. O spike da F04 (EP03-T11)
  confirma nos três SOs; se falhar, a decisão volta a ser aberta com o resultado medido.

- **Opções:** PyInstaller; Nuitka; CPython autônomo (python-build-standalone) + ambiente
  instalado ao lado.
- **Recomendação:** iniciar o spike com PyInstaller (maduro, licença com exceção que permite
  distribuição). Decidir só após o spike rodar nos três SOs no CI, medindo tamanho,
  tempo de inicialização e falsos positivos de antivírus no Windows.

### D-10
**JavaFX no runtime distribuído**

- **Status:** **Decidida em 2026-12-10** pelo autor — recomendação aprovada: OpenJFX via Maven + runtime com `jlink`/`jpackage`, validado no spike da F02 (EP01-T08).

- **Opções:** OpenJFX via dependências Maven + runtime com `jlink`; JDK que já inclui JavaFX
  (distribuições "Full/FX" de terceiros).
- **Recomendação:** OpenJFX via Maven, para manter as dependências explícitas e
  independentes de fornecedor de JDK. Validar no spike da Fase 02 (a aplicação roda no
  classpath, não como módulo, por causa do Spring Boot; isso tem implicações conhecidas no
  lançamento do JavaFX que o spike deve cobrir).

### D-11
**Versões fixadas**

- **Status:** **Decidida em 2026-12-10** pelo autor — estratégia aprovada: fixar a versão estável mais recente compatível no início de cada fase e registrá-la no ADR correspondente. As versões concretas são escolhidas e registradas na F02 (Java/Spring/JavaFX) e na F04 (Python).

- **Recomendação:** no início de cada fase, fixar a versão estável mais recente compatível:
  Spring Boot (compatível com Java 21), OpenJFX, Python (uma única versão menor ≥ 3.12,
  validada com o empacotador de D-09), FastAPI/Pydantic. Registrar no ADR correspondente.
- **Observação:** Java 21 é LTS e está definido no documento mestre; não há motivo técnico
  identificado para trocá-lo agora.

### D-12
**Coordenadas Maven e pacote base**

- **Status:** **Decidida em 2026-12-10** pelo autor — recomendação aprovada: `groupId` `io.github.brunocorreiadev`, pacote base `io.github.brunocorreiadev.docgen`.

- **Recomendação:** `groupId` `io.github.brunocorreiadev`, pacote `io.github.brunocorreiadev.docgen`
  (hífens não são válidos em pacotes Java). Alternativa: um domínio próprio, se existir.

### D-13
**Renderização de Markdown e diagramas na interface**

- **Contexto:** conteúdo gerado por IA é não confiável. Um `WebView` renderizando HTML livre pode
  executar scripts; uma imagem com URL remota exfiltra dados ao ser carregada.
- **Recomendação:** formato de diagrama **Mermaid** (texto, renderizado nativamente pelo GitHub
  nos documentos exportados). Para a visualização no app, avaliar em spike na Fase 06:
  (a) Markdown convertido em nós JavaFX nativos, sem WebView; (b) WebView com HTML sanitizado,
  scripts desabilitados para Markdown e carregamento remoto bloqueado; diagramas renderizados
  com biblioteca local embarcada em visualização isolada. Requisito fixo: nenhum recurso remoto
  carregado.
- **Implementação provisória (PR #21, 2026-12-11), aguardando decisão do autor:** opção (a), sem
  spike comparativo. Parser próprio e pequeno (`docgen-desktop`, pacote `markdown`) para o
  subconjunto que os modelos produzem — títulos, parágrafos, listas, citações, blocos de código,
  tabelas, ênfase, código em linha e links — exibido com `TextFlow`, `Label` e `GridPane`. HTML é
  mostrado como texto; imagens viram um marcador com o endereço; links mostram o endereço e não
  abrem nada. O trabalho de análise é limitado (entrada hostil roda em tempo linear). Diagramas
  Mermaid aparecem como bloco de código; renderizá-los fica para depois. Um teste varre as fontes
  e proíbe `WebView`, `ImageView`, `new Image(`, `Hyperlink`, `HostServices` e `java.awt.Desktop`.

### D-14
**Interpretação de `.gitignore`**

- **Opções:** JGit (somente as classes de regras de ignore); implementação própria.
- **Recomendação:** JGit — a semântica de `.gitignore` tem muitos casos de borda; licença EDL
  (BSD-3). A dependência só é adicionada na fase do inventário e com essa justificativa.
- **Implementação provisória (PR #21, 2026-12-11), aguardando decisão do autor:** JGit 7.8
  (`IgnoreNode`), só para as regras de ignore, em `RepositoryInventory`/`IgnoreRules`. O JGit 8
  exige Java 25, por isso a 7.8. `.git/info/exclude` e o ignore global não são lidos.

### D-15
**Detecção de hardware**

- **Recomendação:** biblioteca OSHI (MIT) no Java para CPU, RAM, disco e GPU. VRAM é exibida
  como "informada pelo sistema" e tratada como melhor esforço; quando indisponível, a interface
  diz que não foi possível detectar em vez de estimar.
- **Implementação provisória (PR #21, 2026-12-11), aguardando decisão do autor:** OSHI 7.8 em
  `HardwareService`. VRAM vazia quando o sistema não informa; `ModelFit` estima o encaixe de um
  modelo com margem heurística.

### D-16
**Catálogo de modelos**

- **Contexto:** até onde foi verificado, o Ollama não oferece API documentada para listar a
  biblioteca pública de modelos. "Listar modelos compatíveis" exige outra fonte.
- **Recomendação:** catálogo curado em `infrastructure/catalog/` (JSON versionado) com nome,
  tags, tamanho de download, memória estimada, licença do modelo, fonte e data de verificação.
  Recomendações exibem a fonte e a data. A verificação de que não existe API será refeita no
  spike da Fase 05.
- **Situação (PR #21, 2026-12-11):** o spike confirmou a ausência de API de catálogo
  ([relatório](../desenvolvimento/spike-ollama.md)). O catálogo **não** foi criado: os dados
  precisam ser verificados na fonte, com data.

### D-17
**Instalação do Ollama**

- **Recomendação:** não embutir nem instalar automaticamente. O DocGen detecta se o Ollama está
  acessível, mostra a versão e, se ausente, exibe instruções oficiais por SO e um botão
  "verificar novamente". Embutir aumentaria instalador, responsabilidade de atualização e
  superfície de suporte.
- **Implementação provisória (PR #21, 2026-12-11), aguardando decisão do autor:**
  `ModelService.status()` detecta o Ollama e devolve `UNAVAILABLE` quando ele não responde; nada é
  instalado. As instruções por SO e o botão "verificar novamente" ficam para a tela da Fase 06.

### D-18
**Idiomas**

- **Status:** **Decidida em 2026-12-10** pelo autor — recomendação aprovada: código, identificadores, mensagens de commit e contrato em inglês; documentação do projeto em pt-BR; README raiz em inglês antes da primeira publicação; interface com i18n desde a F02 (pt-BR padrão, en).

- **Recomendação:** código, identificadores, commits e contrato em inglês (padrão do ecossistema
  e de contribuições open source); documentação de projeto em pt-BR, com README em inglês antes
  da primeira publicação; interface com i18n desde a Fase 02 (pt-BR padrão, en).

### D-19
**Fonte da verdade de artefatos editáveis**

- **Recomendação:** rascunhos e versões ficam no banco (metadados) e na pasta de dados
  (conteúdo). O repositório do usuário só recebe arquivos por exportação/aplicação autorizada.
  Arquivos alterados manualmente no repositório podem ser reimportados como nova versão.
- **Implementação provisória (PR #21, 2026-12-11), aguardando decisão do autor:** Versões de
  documentos ficam no **banco** (que está na pasta de dados), não em arquivos soltos: ganha
  transação, cascata ao remover o projeto e o backup antes de migração. O repositório só recebe
  arquivos por `AuthorizedWriter` (aplicação com diferença e confirmação, ou exportação), e um
  arquivo alterado lá pode ser reimportado como nova versão (`IMPORTED`). Se o autor preferir
  arquivos na pasta de dados, a troca fica restrita ao `DocumentService`.
- **Complemento (2026-12-17):** o arquivo que uma aplicação substitui também vira versão
  (`IMPORTED`), em vez de cópia em `backups/files/` ([ADR 0010](../adr/0010-arquivo-substituido-como-versao.md), D-27).

### D-20
**Ferramentas de qualidade**

- **Status:** **Decidida em 2026-12-10** pelo autor — abordagem aprovada: as ferramentas concretas (formatação, lint, cobertura, tipos, varredura de dependências) são escolhidas e justificadas em F01-T05, sem metas arbitrárias de cobertura no início.

- **A decidir em F01-T05:** formatação e lint Java (ex.: Spotless), cobertura (ex.: JaCoCo),
  lint/format Python (ex.: Ruff), checagem de tipos Python (ex.: mypy), varredura de
  dependências vulneráveis. Cada ferramenta entra com justificativa e sem bloquear o build por
  métricas arbitrárias de cobertura no início.

### D-21
**Testes de interface**

- **Recomendação:** fluxos ponta a ponta executados pela camada de serviços de aplicação (sem UI)
  com engine real e `FakeProvider`. Para a UI, avaliar TestFX em modo headless em spike; se
  instável no CI, manter testes de ViewModel + roteiro de verificação manual documentado.
- **Implementação provisória (PR #21, 2026-12-11), aguardando decisão do autor:** Os fluxos da Fase
  05 (fila, modelos, análise, documentos, chat) são testados pela camada de serviço com a engine
  real e o `FakeProvider` (`--fake-provider`).

### D-22
**Assinatura de instaladores**

- **Contexto:** sem assinatura, o Windows (SmartScreen) e o macOS (Gatekeeper) exibem alertas ou
  bloqueiam a execução. Certificados têm custo para o autor. No Windows 11 com o Controle Inteligente de
  Aplicativos ligado, um programa sem assinatura e desconhecido não roda, e não há como liberar um só
  ([o que o guia diz](../usuario/instalacao.md#o-windows-11-bloqueia-e-não-deixa-continuar)).
- **Recomendação:** decidir na Fase 08; até lá, documentar o processo de abrir aplicativos não
  assinados e publicar checksums SHA-256.
- **Implementação provisória (PR #21, 2026-12-11), aguardando decisão do autor:** instaladores
  sem assinatura. O `package.sh` grava `SHA256SUMS` ao lado de cada instalador; o workflow
  `release.yml` (tag `v*`) junta os três instaladores numa release em rascunho com um `SHA256SUMS`
  único. O [guia de instalação](../usuario/instalacao.md) ensina a conferir o hash e a abrir o
  aplicativo não assinado no Windows (SmartScreen) e no macOS (Gatekeeper).

### D-23
**Ollama fora de loopback**

- **Recomendação:** na v1, aceitar apenas endereços de loopback para o Ollama. Ollama em outra
  máquina da rede tira dados da máquina do usuário e contraria P1/P2.
- **Implementação provisória (PR #21, 2026-12-11), aguardando decisão do autor:** Validado nos dois
  lados: `docgen.engine.ollama-url` no Java e `ollama_url` do handshake na engine aceitam só
  `127.0.0.1`, `localhost` e `[::1]`. O teste `test_no_egress.py` prova que a engine não abre
  conexão fora de loopback.

### D-24
**Concorrência de inferência**

- **Recomendação:** uma inferência por vez, com fila visível; demais operações (inventário,
  edição) continuam concorrentes.
- **Implementação provisória (PR #21, 2026-12-11), aguardando decisão do autor:** `AiOperations` com
  uma faixa de inferência (uma por vez) e uma de downloads, fila visível e cancelamento de operações
  na fila e em execução.

### D-25
**Versão do Python da engine**

- **Contexto:** a engine foi implementada com o Python 3.13 (ADR 0007). Em 2026-12-10, o 3.14.6
  é a versão estável mais recente oferecida pelo uv, e as dependências declaram suporte a ela.
  Pelo D-11, a fase fixaria a estável mais recente compatível.
- **Evidência:** num teste em cópia separada, no Linux, com o 3.14: ruff, mypy, 105 testes,
  build com PyInstaller (52 MB) e testes de integração contra o binário passaram. Windows e
  macOS não foram testados com o 3.14.
- **Recomendação:** migrar para o 3.14 num PR do segmento Python, com o CI nos três sistemas como
  validação. Se algum SO falhar, manter o 3.13 e registrar o motivo aqui.


### D-26
**Cofre de chaves no macOS e no Linux**

- **Status:** **Decidida em 2026-12-17** pelo autor — [ADR 0009](../adr/0009-cofre-de-chaves-macos-linux.md) aceito: Keychain no macOS e Secret Service no Linux, sem esperar o D-22.

- **Contexto:** o ADR 0008 sela a chave do banco com DPAPI no Windows. No macOS e no Linux, a chave fica num arquivo `0600` numa pasta `0700`: uma cópia da pasta de dados inteira leva a chave junto.
- **Opções:** Keychain (Security.framework, via JNA) no macOS; Secret Service (libsecret, via D-Bus) no Linux, com o arquivo como alternativa quando não houver serviço de segredos ativo.
- **Pontos de atenção:** no macOS, um executável não assinado (D-22) faz o Keychain pedir autorização de novo a cada atualização; no Linux, ambientes sem sessão gráfica não têm serviço de segredos.
- **Recomendação:** não esperar a assinatura (D-22). O [ADR 0009](../adr/0009-cofre-de-chaves-macos-linux.md) propõe o Keychain e o Secret Service já, aceitando no macOS um novo pedido de autorização a cada atualização até o D-22 ser resolvido.

### D-27
**Cópia do arquivo substituído**

- **Status:** **Decidida em 2026-12-17** pelo autor — [ADR 0010](../adr/0010-arquivo-substituido-como-versao.md): o arquivo que uma aplicação substitui fica como versão do documento, no banco cifrado.

- **Contexto:** o `AuthorizedWriter` copiava o arquivo substituído para `<dados>/backups/files/`, em texto puro, sem tela para restaurar e sem retenção. Com o banco cifrado (ADR 0008, ADR 0009), essas cópias eram o único conteúdo do usuário legível numa cópia da pasta de dados (auditoria técnica, S-01).
- **Opções:** cifrar as cópias em arquivo; definir só uma política de retenção; guardar o arquivo como versão do documento; tabela própria no banco com tela de restauração.
- **Recomendação:** guardar como versão `IMPORTED` e restaurar aplicando essa versão; recusar a substituição de um arquivo que não pode ser guardado; exportação sem cópia, com aviso.
