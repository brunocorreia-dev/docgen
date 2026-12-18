# DocGen — Plano de Implementação por Fases

| Campo | Valor |
|---|---|
| Status | **Proposto** — aguardando aprovação do autor |
| Relacionados | [Backlog](backlog.md), [Matriz de riscos](matriz-de-riscos.md), [Decisões pendentes](../arquitetura/decisoes-pendentes.md) |

## 1. Regras gerais

- Desenvolvimento incremental: cada fase termina com entregas verificáveis e critérios de
  aceitação atendidos. **Compilar não é critério de conclusão.**
- Nenhuma implementação começa sem autorização explícita do autor (pedido direto, issue com
  a etiqueta `agente:implementar` ou manutenção previamente autorizada).
- Trabalho em branches; entrega por Pull Request; nada direto na `main`.
- **Poucas branches:** no máximo 2–3 branches de trabalho durante todo o projeto, cada uma
  dedicada a um segmento distinto (ex.: documentação/governança, Java, Python) e sem arquivos
  em comum, para que nenhuma gere conflito com as outras. Após o merge, a branch do segmento é
  recriada a partir da `main` e reaproveitada, em vez de criar uma nova.
- Commits pequenos e objetivos, em inglês (D-18), com autoria exclusiva de Bruno Correia.
- Segurança é entregue **em cada fase** junto com a funcionalidade; a Fase 07 é de auditoria e
  correção (D-04, decidida em 2026-12-10).
- Tarefas marcadas **[D-04]** foram acrescentadas pela decisão D-04 (spikes de empacotamento e
  esqueleto ponta a ponta antecipados) e fazem parte obrigatória das fases em que aparecem.

### Definição de Pronto (DoD) — vale para toda tarefa de implementação

1. Critérios de aceitação da tarefa atendidos e demonstráveis.
2. Testes automatizados cobrindo o comportamento novo, incluindo casos de erro; build completo verde.
3. Controles de segurança aplicáveis implementados e testados.
4. Documentação atualizada (README do módulo, ADR ou decisão pendente, se algo mudou).
5. PR revisado e aprovado pelo autor.
6. Nenhuma funcionalidade planejada descrita como implementada.

## 2. Visão das fases

```mermaid
flowchart LR
    F01["F01<br/>Arquitetura e<br/>documentação"] --> F02["F02<br/>Fundação Java"]
    F02 --> F03["F03<br/>Persistência"]
    F02 --> F04["F04<br/>Engine Python"]
    F03 --> F05["F05<br/>IA e pipelines"]
    F04 --> F05
    F03 --> F06["F06<br/>Workspace e UI"]
    F05 --> F06
    F06 --> F07["F07<br/>Auditoria de<br/>segurança e qualidade"]
    F07 --> F08["F08<br/>Distribuição"]
```

F03 e F04 podem avançar em paralelo após F02. As telas de projeto (F06) podem começar após F03,
antes de F05 terminar.

| Fase | Objetivo | Marco de saída |
|---|---|---|
| F01 | Fundação documental e de governança | Documentos aprovados, decisões bloqueantes da F02 tomadas, estrutura e padrões no repositório, contrato v1 rascunhado |
| F02 | Esqueleto Java executável | App JavaFX abre e fecha com contexto Spring (sem servidor web — D-01); CI verde; [D-04] spike de jpackage nos 3 SOs |
| F03 | Persistência e projetos | CRUD de projetos persistido com H2 + Flyway, testado |
| F04 | Engine Python e comunicação | Java inicia, autentica, usa e encerra a engine; [D-04] esqueleto ponta a ponta e spike de empacotamento da engine |
| F05 | IA e pipelines | Análise de código e geração de README/ARCHITECTURE com Ollama, validadas com `FakeProvider` |
| F06 | Workspace e interface | Fluxos do MVP utilizáveis pela interface |
| F07 | Auditoria de segurança e qualidade | Revisão de ameaças, testes ponta a ponta, correções |
| F08 | Distribuição | Instaladores testados em ambientes limpos, documentação de instalação |

---

## 3. FASE 01 — Arquitetura e documentação (plano detalhado)

**Objetivo:** deixar decidido, documentado e configurado tudo o que a Fase 02 precisa para
começar sem improviso.

**Entrada:** documento mestre.
**Saída:** documentos aprovados, decisões bloqueantes resolvidas, repositório com estrutura e
padrões, contrato v1.

### Tarefas

| ID | Tarefa | Depende de | Entregável | Critérios de aceitação |
|---|---|---|---|---|
| F01-T01 | Produzir os 13 artefatos iniciais (esta entrega) | — | `docs/` completo | Documentos coerentes entre si; pendências identificadas com recomendação; revisão de consistência apresentada. |
| F01-T02 | Revisão e aprovação dos artefatos | T01 | Status dos documentos e ADRs atualizados para Aceito/Rejeitado | Cada ADR com status final; ajustes pedidos aplicados. |
| F01-T03 | Resolver decisões bloqueantes da F02 — **concluída em 2026-12-10** (D-01, D-04, D-10, D-11, D-12, D-18, D-20 decididas) | T02 | `decisoes-pendentes.md` atualizado; ADRs atualizados | Nenhuma decisão marcada "Bloqueia F02" permanece aberta. |
| F01-T04 | Escolher e adicionar a licença (D-02) | T02 | `LICENSE`, seção de licença no README | Arquivo de licença oficial e íntegro; README cita a licença. |
| F01-T05 | Padrões de desenvolvimento | T03 | `CONTRIBUTING.md`, `docs/desenvolvimento/padroes.md`, `.editorconfig`, `.gitignore` (Java, Python, IDEs, pasta de dados) | Documenta: estratégia de branches, convenção de commits, fluxo de PR, DoD, padrões de código Java/Python, ferramentas de qualidade (D-20), política de dependências (justificativa + licença), regra de autoria. |
| F01-T06 | Modelo de ameaças e política de segurança | T02 | `docs/arquitetura/modelo-de-ameacas.md`, `SECURITY.md` | Ativos, fronteiras de confiança, ameaças por componente, controle e teste correspondente para cada ameaça; canal de reporte de vulnerabilidade. |
| F01-T07 | Contrato v1 (D-06, D-07) | T03 | `contracts/engine-api/v1/openapi.yaml`, `examples/`, `CHANGELOG.md` | Define handshake (formato da linha de stdout), `GET /v1/health`, `POST /v1/shutdown`, `POST /v1/operations/{id}/cancel`, modelo de erro com códigos estáveis, envelope de eventos NDJSON. Arquivo válido em um validador OpenAPI 3.1. |
| F01-T08 | Estrutura do repositório | T02 | Diretórios da [estrutura aprovada](../arquitetura/estrutura-repositorio.md) com `README.md` de propósito em cada módulo; remoção de `main.py` | Estrutura confere com o documento aprovado; nenhum código de produto ainda. |
| F01-T09 | Templates e governança do GitHub | T05 | `.github/pull_request_template.md`, templates de issue, etiqueta `agente:implementar` | Template de PR com: objetivo, decisões/ADRs relacionados, como testar, checklist de DoD. Etiqueta criada. Proteção da `main` configurada pelo autor nas configurações do GitHub (exige PR). |
| F01-T10 | README raiz em inglês (D-18) | T04 | `README.md` | Descreve o propósito, o status real ("em desenvolvimento, sem release"), licença e links para `docs/`. Nada planejado descrito como pronto. |

### Situação das tarefas (2026-12-10)

| Tarefa | Situação |
|---|---|
| F01-T01 | Concluída (PR #1). |
| F01-T02 | Concluída: ADRs 0001–0005 aceitos em 2026-12-10. |
| F01-T03 | Concluída. |
| F01-T04 a F01-T10 | Concluídas (PR #3). |
| F01-T07 | Contrato v1.0 vigente após a aprovação de D-06 e D-07. |
| F01-T09 | Etiqueta criada. **Ação do autor pendente:** ativar a proteção da `main` (exigir PR) e o relato privado de vulnerabilidades nas configurações do GitHub. |

**Critérios de aceitação da Fase 01:** 1 a 4 atendidos; o 5 (proteção da `main`) depende de
configuração feita pelo autor no GitHub.

### Critérios de aceitação da Fase 01

1. Todos os ADRs 0001–0005 com status final atribuído pelo autor.
2. Nenhuma decisão que bloqueia a F02 em aberto.
3. Licença presente.
4. Padrões, modelo de ameaças e contrato v1 aprovados via PR.
5. Proteção de branch na `main` ativa.

### Ordem sugerida de PRs

1. PR desta entrega (T01) → revisão (T02).
2. PR de decisões + licença (T03, T04).
3. PR de padrões + governança (T05, T09).
4. PR de modelo de ameaças (T06).
5. PR de estrutura + README (T08, T10).
6. PR de contrato v1 (T07).

---

## 4. FASE 02 — Fundação Java

**Objetivo:** aplicação Java executável com ciclo de vida integrado e build confiável.

**Entregas:**
- POM pai e módulos `docgen-backend` e `docgen-desktop`; Maven Wrapper; versões fixadas (D-11).
- Contexto Spring Boot iniciado a partir do JavaFX (ADR 0002), sem servidor web (D-01); janela
  principal vazia com navegação esqueleto e i18n.
- Resolução da pasta de dados por SO; bloqueio de instância única.
- Configuração de logs (arquivo rotativo na pasta de dados; filtro de dados sensíveis).
- CI (GitHub Actions) com `mvn verify` em Linux, Windows e macOS.
- **[D-04]** Spike: `jpackage` do esqueleto nos três SOs via CI; resultado documentado.

**Critérios de aceitação:**
1. `./mvnw verify` passa localmente e no CI nos três SOs.
2. Teste: backend sobe e desce sem JavaFX no classpath.
3. Teste: fechar a janela encerra o contexto Spring e libera o bloqueio de instância.
4. Teste: segunda instância é recusada com mensagem clara.
5. Teste confirma que nenhuma porta é aberta pelo Java (D-01).
6. **[D-04]** Instalador do esqueleto abre a janela em cada SO (verificação documentada com
   capturas ou log do CI).

### Situação da Fase 02 (2026-12-10)

| Critério | Situação | Evidência |
|---|---|---|
| 1. `./mvnw verify` nos três SOs | Atendido | CI `java`, job `verify` (PRs #5–#7) |
| 2. Backend sobe e desce sem JavaFX | Atendido | `DocGenBootstrapTest`; Enforcer proíbe `org.openjfx` no backend |
| 3. Fechar encerra o contexto e libera o bloqueio | Atendido | `ApplicationLifecycleTest`, `DesktopLifecycleTest`; modo de fumaça encerra pelo `stop()` |
| 4. Segunda instância recusada com mensagem | Atendido | `DesktopLifecycleTest`; execução manual: mensagem e código de saída 2 |
| 5. Nenhuma porta aberta pelo Java | Atendido (verificação só no Linux) | `DocGenBootstrapTest` lê `/proc/net/tcp*` |
| 6. Instalador abre a janela em cada SO | Atendido após o merge do PR #7 | Job `package`: instala `.deb`/`.msi`/`.dmg` e roda o teste de fumaça; [relatório do spike](../desenvolvimento/spike-empacotamento-desktop.md) |

**Fase 02 concluída** em 2026-12-10, com o aceite do [ADR 0006](../adr/0006-versoes-da-fundacao-java.md).
As pendências de distribuição do relatório do spike ficam para a Fase 08.

## 5. FASE 03 — Persistência

**Objetivo:** projetos persistidos com segurança de caminhos.

**Entregas:**
- H2 em arquivo, Flyway, `ddl-auto` de validação, backup pré-migração (ADR 0003).
- Entidades e migrações: `project`, `project_setting`, `app_setting`, `operation`.
- Serviço de aplicação de projetos: criar, listar, abrir, configurar, remover (remover projeto
  **não** apaga o repositório do usuário).
- Política de caminhos do guardião de arquivos: normalização, verificação de existência,
  permissão de leitura, rejeição de caminhos de sistema sensíveis como raiz de projeto.

**Critérios de aceitação:**
1. Testes de persistência com banco real em diretório temporário.
2. Teste de migração a partir de fixture de versão anterior (a partir da V2).
3. Testes de caminho: relativo, `..`, symlink, inexistente, sem permissão.
4. Remoção de projeto comprovadamente não toca o sistema de arquivos do repositório.

### Situação da Fase 03 (2026-12-10)

| Critério | Situação | Evidência |
|---|---|---|
| 1. Persistência com banco real em diretório temporário | Atendido | `DatabaseTest`, `ProjectServiceTest`, `SettingsServiceTest`, `OperationServiceTest`, `MigrationBackupTest` (PR #14) |
| 2. Migração a partir de fixture da versão anterior | Adiado para a V2 (ainda não há versão anterior) | O backup pré-migração já é testado com uma migração só de teste (`MigrationBackupTest`) |
| 3. Caminhos: relativo, `..`, symlink, inexistente, sem permissão | Atendido | `RepositoryPathPolicyTest`; o caso sem permissão roda no Linux e no macOS e fica desativado no Windows (sem permissões POSIX) |
| 4. Remover projeto não toca o repositório | Atendido | `ProjectServiceTest` compara caminho, tamanho, data e SHA-256 de cada arquivo antes e depois |

**Fase 03 concluída** em 2026-12-10 (PR #14), com o critério 2 adiado até existir a V2.
No mesmo PR: o CI do Windows passou a usar o `mvnw.cmd` (estava quebrado desde o PR #10) e o
CodeQL apontou o `BACKUP TO` montado por concatenação, corrigido com parâmetro.
O app empacotado passou de 117 MB para 148 MB com JPA, Flyway e H2; o Spring sobe em cerca de 2,8 s.
A tela de projetos fica para a Fase 06 e o uso das configurações de arquivos, para a Fase 05.

## 6. FASE 04 — Engine Python

**Objetivo:** engine que o Java controla com segurança.

**Entregas:**
- Projeto `docgen-ai` (D-08), estrutura em `src/`, Pytest.
- FastAPI com rotas do contrato v1: health, shutdown, cancelamento; autenticação; validação de `Host`;
  handshake via stdout; leitura do token via stdin; vigia de EOF.
- Java: gerenciador do processo (início, handshake, health, reinício com backoff, encerramento),
  cliente HTTP com timeouts e leitura NDJSON, mapeamento de erros.
- Testes de contrato nos dois lados com `contracts/engine-api/v1/examples`.
- CI com Pytest nos três SOs.
- **[D-04]** Esqueleto ponta a ponta: ação na UI → operação → engine (`FakeProvider`, rota "eco") →
  resultado exibido.
- **[D-04]** Spike de empacotamento da engine (D-09) iniciada pelo Java instalado, nos três SOs.

**Critérios de aceitação:**
1. Testes de segurança da engine (token, `Host`, bind).
2. Testes de ciclo de vida no Java com engine real: handshake, contrato incompatível, queda e
   reinício, encerramento sem órfãos, morte do Java simulada.
3. Com a engine indisponível, funcionalidades da F03 continuam operando (teste).
4. **[D-04]** Esqueleto ponta a ponta demonstrado; spike de empacotamento com resultado documentado
   e D-09 decidida.

### Situação da Fase 04 (2026-12-10)

| Critério | Situação | Evidência |
|---|---|---|
| 1. Segurança da engine (token, `Host`, bind) | Atendido | `tests/unit/test_security.py` e `tests/integration/test_engine_process.py` (sem token, token errado, `Host` errado, só loopback, token fora da saída), nos três SOs e contra o binário empacotado (PR #17) |
| 2. Ciclo de vida no Java com engine real | Atendido | `EngineLifecycleTest` e `EngineStartFailureTest`: handshake, contrato 2.x recusado, handshake inválido ou mudo, queda e reinício, desistência após reinícios demais, encerramento sem órfão, morte do Java simulada. No CI, a falta da engine reprova o build (`DOCGEN_REQUIRE_ENGINE`) (PR #18) |
| 3. F03 funciona com a engine indisponível | Atendido | `EngineDiagnosticsTest`: com a engine fora, projetos continuam funcionando e as chamadas de IA falham de forma controlada; sem engine configurada, a aplicação sobe (PR #18) |
| 4. Esqueleto ponta a ponta e spike de empacotamento | Atendido | Área "Modelos de IA": botão → operação `ENGINE_ECHO` persistida → engine → resultado na tela. O app instalado inicia a engine embutida, faz o eco e a encerra nos três SOs ([relatório](../desenvolvimento/spike-empacotamento-desktop.md#fase-04--engine-python-embutida-ep03-t11-d-09)); D-09 decidida (PRs #16, #17, #18) |

Implementada nos PRs #16 (contrato 1.1), #17 (engine), #18 (Java, interface e instaladores) e
#19 (telemetria do FastAPI desligada). A fase fica concluída com o merge do #18.
No caminho: o FastAPI 0.167 trouxe `opentelemetry-api` e telemetria embutida, desligada na engine
e bloqueada no ambiente do processo (#18, #19); a assinatura do `jpackage` no macOS exigiu montar o
app antes de incluir a engine (#18). Versões Python no [ADR 0007](../adr/0007-versoes-da-engine-python.md),
com a troca para o 3.14 em aberto na D-25.

## 7. FASE 05 — Inteligência artificial

**Objetivo:** primeiros pipelines úteis com Ollama, com controles de contexto.

**Entregas:**
- `ModelProvider`, `OllamaProvider`, `FakeProvider` (ADR 0005); spike de versões do Ollama
  (rotas, saída estruturada, cancelamento de download, ausência de API de catálogo — D-16).
- Gerenciamento de modelos via engine: status, instalados, detalhes, download com progresso,
  remoção, teste de inferência. Hardware no Java (D-15).
- Guardião de arquivos completo: inventário, `.gitignore` (D-14), exclusões, limites, filtro de
  segredos, relatório de incluídos/excluídos.
- Analisadores determinísticos: linguagens, manifestos e dependências.
- Pipelines: análise de código (relatório) e geração de README.md e ARCHITECTURE.md, com saída
  estruturada validada e versão de prompt.
- Operações: fila (D-24), estados persistidos, cancelamento.
- Chat sem ferramentas: conversa com contexto do projeto, streaming, cancelamento, histórico no Java.

**Critérios de aceitação:**
1. Pipelines testados com `FakeProvider` (sucesso, saída inválida, timeout, cancelamento).
2. Testes do guardião: arquivos sensíveis excluídos, segredos redigidos, limites respeitados,
   symlinks não seguidos, `.gitignore` respeitado.
3. Teste de "sem tráfego de saída" fora de loopback.
4. Execução real com Ollama em um repositório de exemplo documentada (teste manual marcado,
   fora do CI padrão).

### Situação da Fase 05 (2026-12-11)

| Critério | Situação | Evidência |
|---|---|---|
| 1. Pipelines testados com `FakeProvider` (sucesso, saída inválida, timeout, cancelamento) | Atendido (aguarda revisão) | `tests/unit/test_pipelines.py`, `test_generation.py` e `test_runner.py` na engine; no Java, `EngineAiPipelinesTest` e os testes de serviço (`AiOperationsTest`, `ModelServiceTest`, `AnalysisServiceTest`, `DocumentServiceTest`, `ChatServiceTest`) com a engine real em `--fake-provider` |
| 2. Testes do guardião | Atendido (aguarda revisão) | `FileGuardianTest` (sensíveis, `.gitignore` com negação e aninhado, regras do projeto, links dentro e fora da raiz, laço de links, arquivo trocado por link, limites, binários), `SecretRedactorTest`, `SensitiveFilesTest`, `AuthorizedWriterTest` |
| 3. Sem tráfego de saída fora de loopback | Atendido (aguarda revisão) | `tests/integration/test_no_egress.py`: a engine roda sob um *audit hook* que recusa e relata conexões e resoluções de nome fora de loopback, passando por todas as rotas do contrato 1.2 contra um Ollama simulado |
| 4. Execução real com Ollama documentada | **Pendente** | `tests/manual/test_real_ollama.py` (marcador `ollama`) pronto; precisa rodar numa máquina com Ollama. O [spike](../desenvolvimento/spike-ollama.md) verificou a API pela documentação oficial |

Implementada no PR #21 (contrato 1.2, engine, guardião, serviços Java). Ficaram para depois: o
catálogo de modelos (D-16, dados a verificar na fonte) e a execução real do critério 4. As
recomendações de D-14, D-15, D-17, D-19, D-21, D-23 e D-24 foram adotadas provisoriamente e estão
marcadas assim em [decisões pendentes](../arquitetura/decisoes-pendentes.md).

## 8. FASE 06 — Workspace e interface

**Objetivo:** fluxos do MVP utilizáveis.

**Entregas:**
- Telas: painel, projetos, estrutura de diretórios, análise (com relatório de contexto), documentos
  (visualização segura de Markdown — D-13, editor, versões, diferença, aplicação autorizada),
  chat, IA (status, modelos, hardware, downloads), histórico, configurações.
- Indicadores de processamento e cancelamento ligados às operações.
- Estado "engine indisponível" claro, com funcionalidades sem IA ativas.

**Critérios de aceitação:**
1. Fluxos ponta a ponta pela camada de serviços passando (D-21).
2. Nenhuma escrita no repositório sem confirmação com diferença (teste de serviço + verificação manual).
3. Visualização de Markdown não carrega recurso remoto (teste com documento contendo imagem remota).
4. Thread JavaFX livre de I/O (verificação).

### Situação da Fase 06 (2026-12-11)

| Critério | Situação | Evidência |
|---|---|---|
| 1. Fluxos ponta a ponta pela camada de serviços (D-21) | Atendido (aguarda revisão) | Testes de serviço com a engine real em `--fake-provider`: `AnalysisServiceTest`, `DocumentServiceTest` (gerar → editar → diferença → aplicar → importar → exportar), `ChatServiceTest`, `ModelServiceTest`, `EngineAiPipelinesTest`. Na interface, cada área tem ViewModel testado com backend falso (`*ViewModelTest`), e o *smoke test* monta todas as áreas |
| 2. Nenhuma escrita no repositório sem confirmação com diferença | Atendido (aguarda revisão; falta a verificação manual) | `AuthorizedWriterTest` e `DocumentServiceTest` (sem confirmação, sem permissão, arquivo alterado depois da revisão → recusado); `DocumentsViewModelTest` (a escrita só acontece depois que o diálogo com a diferença responde sim) |
| 3. Markdown não carrega recurso remoto | Atendido (aguarda revisão) | `MarkdownParserTest` (imagem remota vira marcador de texto; `<img>` e HTML ficam como texto) e `ForbiddenUiCallsTest` (nenhuma fonte do desktop usa `WebView`, `ImageView`, `new Image(`, `Hyperlink`, `HostServices` ou `java.awt.Desktop`) |
| 4. Thread JavaFX livre de I/O | Atendido (aguarda revisão) | `NoBlockingCallOnUiThreadTest`: toda chamada de serviço usada pela interface recusa a thread da interface; as Views só falam com ViewModels, que usam o `UiTaskRunner` |

Implementada no PR #21. A visualização de Markdown seguiu a opção (a) de D-13 (nós nativos, sem
`WebView`), adotada provisoriamente. A verificação manual do critério 2 e a execução real com
Ollama (critério 4 da Fase 05) ficam para uma máquina com interface gráfica e Ollama.

## 9. FASE 07 — Segurança e qualidade

**Objetivo:** auditoria independente do que foi construído.

**Entregas:** revisão do modelo de ameaças contra a implementação; testes adversariais (repositório
com prompt injection, symlinks maliciosos, arquivos gigantes, nomes de arquivo patológicos, segredos
plantados); varredura de dependências; revisão de logs; correções; testes ponta a ponta dos fluxos
principais.

**Critérios de aceitação:** toda ameaça do modelo tem controle e teste; nenhuma vulnerabilidade
alta aberta; suíte completa verde nos três SOs.

### Situação da Fase 07 (2026-12-11)

| Critério | Situação | Evidência |
|---|---|---|
| 1. Toda ameaça do modelo tem controle e teste | Atendido (aguarda revisão) | Tabela de conferência na [seção 7 do modelo de ameaças](../arquitetura/modelo-de-ameacas.md#7-conferência-da-fase-07-2026-12-11): T-01 a T-25 com controle e teste, exceto T-19 (anexos, pós-MVP). Testes adversariais novos: `AdversarialRepositoryTest` (links para fora e em laço, FIFO, arquivo esparso de 8 GB, aninhamento, nomes patológicos, segredos plantados, arquivo com instruções), `TokenNeverLoggedTest`, `NoProcessExecutionTest`, `NoHiddenCharactersInSourcesTest`, `MaskingMessageConverterTest`, `SafeTextTest` e `test_prompt_injection.py` |
| 2. Nenhuma vulnerabilidade alta aberta | Atendido nas varreduras do CI (aguarda conferência do autor) | pip-audit e osv-scanner sem achados no último commit; os alertas do CodeQL não são legíveis pela sessão que fez a auditoria e precisam ser conferidos na aba *Security* do repositório |
| 3. Suíte completa verde nos três SOs | Ver o CI do PR #21 | Workflows `java.yml` (verify e pacote em Linux, Windows e macOS) e `python.yml` (testes nos três SOs) |

Achados corrigidos na auditoria (detalhes no modelo de ameaças): token da engine no status exibido
quando a engine o repetia na mensagem de falha (T-09); nomes de arquivo sem escape na interface e
nomes reservados aceitos na escrita (T-06); linhas de log forjáveis por quebras de linha em
mensagens vindas de fora; caracteres invisíveis escritos literalmente no código-fonte; origem do
modelo ausente na confirmação de download (T-25).

## 10. FASE 08 — Distribuição

**Objetivo:** instaladores para Linux, Windows e macOS.

**Entregas:** pipeline de build de instaladores no CI; engine empacotada incluída; fluxo de
primeira execução (detecção do Ollama — D-17, escolha e download de modelo com consentimento);
testes em máquinas/VMs limpas; documentação de instalação; checksums; decisão sobre assinatura (D-22).

**Critérios de aceitação:** em ambiente limpo de cada SO, instalar → configurar Ollama → baixar
modelo → criar projeto → gerar README revisado, sem instalar Java ou Python; desinstalação documentada.

### Situação da Fase 08 (2026-12-17)

| Entrega ou critério | Situação | Evidência |
|---|---|---|
| Pipeline de instaladores no CI, com a engine embutida | Feito (desde a Fase 04) | Job `package` de `java.yml`: `.deb`, `.msi` e `.dmg` com Java, JavaFX e engine; instalação e teste de fumaça nos três SOs |
| Checksums | Feito (aguarda revisão) | `package.sh` grava `SHA256SUMS` ao lado do instalador; `release.yml` (tag `v*`) reúne os três instaladores numa release em rascunho com um `SHA256SUMS` único. O workflow só roda com uma tag e ainda não foi exercitado |
| Assinatura (D-22) | Sem assinatura, adotado provisoriamente | Decisão aberta; o guia explica como abrir o aplicativo não assinado no Windows e no macOS |
| Versão e notas da release | Feito (aguarda revisão) | Versão `0.1.0` no código; `release.yml` confere a tag contra `pom.xml`, `pyproject.toml`, `ENGINE_VERSION` e o [`CHANGELOG.md`](../../CHANGELOG.md), e usa a entrada do changelog como texto da release. Tag com sufixo (`v0.1.0-rc.1`) vira pré-release |
| Avisos de terceiros | Feito (aguarda revisão) | Pasta `legal/` em todo instalador ([`infrastructure/packaging/legal`](../../infrastructure/packaging/legal/README.md)); o CI confere nos três SOs |
| Fluxo de primeira execução (D-17) | Feito (aguarda revisão) | "Primeiros passos" no Painel (`FirstSteps`, `FirstStepsTest`): Ollama → modelo (com origem e espaço livre na confirmação) → modelo padrão → projeto → análise → documento. Instruções do Ollama na área Modelos de IA |
| Documentação de instalação e desinstalação | Feito (aguarda revisão) | [Guia de instalação](../usuario/instalacao.md) |
| Critério: em ambiente limpo de cada SO, instalar → Ollama → modelo → projeto → README revisado | **Pendente** | O CI instala e abre o app em máquinas limpas dos três SOs, sem Java nem Python, mas sem Ollama. O caminho completo precisa de uma máquina (ou VM) com Ollama em cada SO |
