# DocGen — Arquitetura Geral

| Campo | Valor |
|---|---|
| Documento | Arquitetura geral |
| Versão | 0.1 (rascunho para aprovação) |
| Autor | Bruno Correia |
| Status | **Proposto** — aguardando aprovação do autor |
| Relacionados | [Visão e escopo](../produto/visao-e-escopo.md), [Diagrama de componentes](diagrama-componentes.md), [Comunicação Java–Python](diagrama-comunicacao-java-python.md), [Estrutura do repositório](estrutura-repositorio.md), [ADRs](../adr/README.md), [Decisões pendentes](decisoes-pendentes.md) |

> Convenção: itens marcados com **[D-xx]** dependem de uma decisão ainda não aprovada,
> registrada em [decisoes-pendentes.md](decisoes-pendentes.md). O texto descreve a
> **recomendação**; ela só passa a valer após aprovação.

---

## 1. Visão geral

O DocGen é composto por **dois processos** na máquina do usuário, mais um serviço externo
gerenciado pelo usuário:

| Processo | Tecnologia | Papel |
|---|---|---|
| **Aplicação DocGen** | Uma JVM: JavaFX (`docgen-desktop`) + Spring Boot (`docgen-backend`) | Autoridade sobre o estado. Interface, persistência, arquivos, segurança, operações, ciclo de vida da engine. |
| **Engine DocGen** | Python + FastAPI (`docgen-ai`) | Especialista sem estado persistente. IA, análise, processamento de documentos, pipelines. |
| **Ollama** (externo) | Instalado pelo usuário | Executa os modelos locais. Acessado somente pela engine. |

```
┌──────────────────────────── JVM (processo 1) ────────────────────────────┐
│  docgen-desktop (JavaFX)  ──chamadas Java em processo──►  docgen-backend │
│                                                          (Spring Boot)   │
└───────────────────────────────────────────────┬──────────────────────────┘
                     HTTP REST, 127.0.0.1, porta dinâmica, token interno
┌───────────────────────────────────────────────▼──────────────────────────┐
│  docgen-ai (Python/FastAPI) — processo 2, iniciado e encerrado pelo Java │
└───────────────────────────────────────────────┬──────────────────────────┘
                              HTTP, 127.0.0.1:11434 (padrão do Ollama)
                                         ┌──────▼──────┐
                                         │   Ollama    │ ──(apenas pull de modelos)──► internet
                                         └─────────────┘
```

Diagramas completos: [componentes](diagrama-componentes.md) e
[comunicação Java–Python](diagrama-comunicacao-java-python.md).

## 2. Drivers arquiteturais

| Driver | Origem | Efeito na arquitetura |
|---|---|---|
| Privacidade e local-first | P1, P2 | Nenhum provedor remoto; serviços apenas em loopback; teste automatizado de ausência de tráfego de saída. |
| Segurança por padrão | P5, seção 7 do documento mestre | Um único ponto de controle de acesso a arquivos (no Java); engine sem acesso direto ao repositório do usuário nem ao banco. |
| Java como autoridade | Seção 4.1 | Estado, persistência, operações e decisões de escrita ficam no Java. A engine só responde a requisições autenticadas. |
| Engine opcional | Seção 4.5 | Funcionalidades sem IA continuam operando com a engine fora do ar. |
| Revisão humana | P7 | Todo resultado de IA é rascunho persistido; escrita em repositório exige aprovação com visualização da diferença. |
| Distribuição sem pré-requisitos | P10, seção 10 | JVM embutida via jpackage; engine empacotada como executável próprio [D-09]. |
| Extensibilidade de provedores | Seção 5 | Interface de provedor na engine; Ollama é a primeira implementação. |

## 3. Responsabilidades por camada

A regra central é: **cada responsabilidade tem um único dono**. A tabela abaixo é a
referência para evitar duplicação entre Java e Python.

| Responsabilidade | Dono | Observação |
|---|---|---|
| Ciclo de vida da aplicação | Java (desktop) | Ponto de entrada, inicialização do Spring, encerramento. |
| Interface do usuário | Java (desktop) | JavaFX. Nunca bloqueia a thread da UI. |
| Projetos, configurações, histórico | Java (backend) | H2 + Flyway. |
| Operações (fila, estado, cancelamento, histórico) | Java (backend) | Java cria o ID da operação e persiste todos os estados. |
| Acesso a arquivos do usuário (leitura e escrita) | Java (backend) | Validação de caminho, `.gitignore`, exclusões, limites, filtro de segredos. **[D-05]** |
| Inventário do repositório (lista de arquivos, tamanhos, extensões) | Java (backend) | Determinístico, sem IA; também alimenta a tela de estrutura. |
| Gerenciamento do processo Python | Java (backend) | Início, handshake, health check, reinício, encerramento. |
| Detecção de hardware | Java (backend) | **[D-15]** Exibida mesmo com engine fora do ar. |
| Persistência de resultados e documentos | Java (backend) | Resultados no H2; conteúdo de documentos em arquivos na pasta de dados. |
| Comunicação com o Ollama | Python (engine) | Incluindo listagem, download, remoção e inferência. |
| Análise de linguagens, tecnologias e dependências | Python (engine) | Sobre o pacote de contexto recebido do Java. |
| Extração de texto de anexos (PDF, DOCX…) | Python (engine) | Recebe os bytes do Java. |
| Prompts, pipelines, validação de saída estruturada | Python (engine) | Prompts versionados junto ao código da engine. |
| Recomendação de modelos | Python (engine) | Recebe o perfil de hardware do Java; usa catálogo curado **[D-16]**. |
| Execução de ferramentas pedidas pelo chat | Java (backend) | A engine apenas **propõe** a chamada; o Java valida permissão e executa (pós-MVP). |

Consequência: **a engine Python não lê o sistema de arquivos do usuário, não acessa o H2
e não grava arquivos**. Ela recebe dados, processa e devolve resultados.

## 4. Aplicação Java

### 4.1. Uma JVM, dois módulos

- `docgen-desktop` contém o ponto de entrada. Ao iniciar, o `Application.init()` do JavaFX
  constrói o contexto Spring; `Application.stop()` fecha o contexto (o que, por sua vez,
  encerra a engine Python). Ver [ADR 0002](../adr/0002-desktop-javafx-com-spring-boot.md).
- `docgen-backend` não depende de JavaFX. A separação é garantida pelo próprio Maven: o
  `pom.xml` do backend não declara dependências de JavaFX, então um `import javafx.*` no
  backend não compila.
- O desktop chama o backend por **interfaces Java de serviços de aplicação**, em processo.
  Não há HTTP entre interface e backend.

### 4.2. Sem servidor HTTP no Java (D-01, decidida em 2026-12-10)

O documento mestre lista Spring Web e "API interna". Como interface e backend estão na mesma
JVM e a comunicação com a engine é sempre **iniciada pelo Java**, nenhum fluxo do MVP exige
que o Java aceite conexões.

**Decisão (aprovada pelo autor em 2026-12-10):** o Spring Boot inicia sem servidor web
(`spring.main.web-application-type=none`) e usa `java.net.http.HttpClient` (JDK) como cliente da
engine. Efeitos:

- nenhuma porta aberta pelo Java → menor superfície de ataque;
- Spring Security deixa de ser necessário enquanto não houver superfície HTTP no Java
  ("quando aplicável", segundo o documento mestre);
- a "API interna" do backend passa a ser o conjunto de interfaces Java de serviços de aplicação.

Se no futuro surgir necessidade real (ex.: integração de editor externo), Spring Web e Spring
Security entram com ADR próprio. Esta decisão **altera a lista de tecnologias do documento
mestre**: Spring Web e Spring Security saem da fundação inicial.

### 4.3. Organização interna do backend

Organização por funcionalidade (package by feature), com camadas internas simples.
Nomes de pacote dependem de [D-12].

| Pacote (feature) | Responsabilidade |
|---|---|
| `workspace` | Projetos, configuração de projeto, histórico do projeto. |
| `files` | Guardião de arquivos: política de caminhos, inventário, filtros, filtro de segredos, montagem do pacote de contexto, escrita autorizada. |
| `operations` | Fila de operações, estados, cancelamento, histórico de execução. |
| `engine` | Gerenciador do processo Python, cliente HTTP, handshake, health check, mapeamento de erros. |
| `documents` | Rascunhos, versões, revisão, exportação. |
| `chat` | Conversas e mensagens (o histórico é do Java; a engine é sem estado). |
| `aimanagement` | Hardware, preferências de modelo, orquestração de download/remoção via engine. |
| `settings` | Configurações globais. |
| `requirements`, `architecture` | Pós-MVP (M3, M4). |
| `shared` | Tipos comuns (IDs, erros, relógio). Mantido pequeno de propósito. |

Regras:

- Persistência via Spring Data; migrações apenas via Flyway.
- Serviços de aplicação são a fronteira pública consumida pelo desktop.
- Tarefas de I/O (chamadas à engine, varredura de arquivos) rodam fora da thread JavaFX,
  em executor dedicado (threads virtuais do Java 21 são candidatas naturais para I/O).

### 4.4. Interface (desktop)

- Padrão **MVVM leve**: View (JavaFX) ↔ ViewModel (estado observável, sem regra de negócio) ↔
  serviço de aplicação do backend.
- Navegação principal: Painel · Projetos · Análise · Documentos · Chat · IA · Histórico ·
  Configurações. Requisitos e Arquitetura entram no pós-MVP.
- Indicadores de processamento ligados às operações do backend (estado, progresso, cancelar).
- Renderização de Markdown e diagramas: **[D-13]** — conteúdo gerado por IA é não confiável;
  a visualização não pode executar scripts arbitrários nem carregar recursos remotos
  (uma imagem Markdown com URL externa vazaria dados — vetor clássico de exfiltração via
  prompt injection).

## 5. Persistência

Detalhes em [ADR 0003](../adr/0003-persistencia-local-h2-flyway.md).

- **H2 em modo arquivo**, embarcado na JVM, na pasta de dados da aplicação.
- **Flyway** aplica migrações na inicialização; backup do arquivo do banco antes de migrar.
- **Bloqueio de instância única**: o H2 em modo arquivo não suporta dois processos; a
  aplicação adquire um bloqueio de arquivo e, se já houver instância aberta, avisa o usuário.
- **Banco guarda metadados** (projetos, configurações, operações, resultados estruturados,
  metadados e versões de documentos, conversas). **Sistema de arquivos guarda conteúdo**
  (rascunhos e versões de documentos, anexos copiados).

Pasta de dados por sistema operacional (proposta):

| SO | Caminho |
|---|---|
| Linux | `$XDG_DATA_HOME/docgen` (padrão `~/.local/share/docgen`) |
| Windows | `%LOCALAPPDATA%\DocGen` |
| macOS | `~/Library/Application Support/DocGen` |

Modelo de domínio inicial (Fase 03) — apenas o necessário; demais tabelas entram com seus módulos:

| Entidade | Campos principais |
|---|---|
| `project` | id, nome, caminho do repositório (normalizado), escrita no repositório permitida (bool), criado/atualizado em |
| `project_setting` | project_id, chave, valor |
| `app_setting` | chave, valor |
| `operation` | id, project_id, tipo, estado, criada/iniciada/finalizada em, modelo, parâmetros (JSON), código e mensagem de erro |

## 6. Engine Python

Detalhes em [ADR 0004](../adr/0004-python-como-servico-fastapi.md).

### 6.1. Organização interna

| Pacote | Responsabilidade |
|---|---|
| `api` | Rotas FastAPI versionadas (`/v1`), autenticação por token, validação de `Host`. |
| `contracts` | Modelos Pydantic que espelham `contracts/engine-api/v1`. |
| `runtime` | Handshake, registro de operações em andamento, cancelamento, vigia de encerramento (EOF no stdin). |
| `providers` | Interface `ModelProvider`; `OllamaProvider`; `FakeProvider` (testes). |
| `analyzers` | Análise determinística: linguagens, manifestos, dependências. |
| `pipelines` | Fluxos com IA: análise de código, geração de documentos, chat; depois requisitos e arquitetura. |
| `prompts` | Templates versionados; o identificador de versão do prompt é devolvido com o resultado. |
| `documents` | Extração de texto de anexos. |
| `validation` | Validação de saídas estruturadas e política de nova tentativa limitada. |

### 6.2. Regras da engine

1. Só escuta em `127.0.0.1`; porta escolhida pelo sistema operacional (porta 0) e informada ao Java.
2. Todas as rotas exigem o token interno, inclusive o health check.
3. Não inicia trabalho por conta própria: sem agendadores, sem tarefas em segundo plano
   não solicitadas.
4. Não acessa o H2, não lê o repositório do usuário, não grava arquivos persistentes.
5. Não executa comandos de sistema derivados de entrada do usuário ou do modelo. Não há rota
   de execução genérica.
6. Encerra sozinha se o processo Java morrer (detecta EOF no stdin).
7. Logs vão para stdout/stderr e são coletados pelo Java; nunca contêm token nem conteúdo
   integral de arquivos.

## 7. Comunicação Java ↔ Python

Resumo; sequência completa em [diagrama-comunicacao-java-python.md](diagrama-comunicacao-java-python.md).

| Aspecto | Proposta |
|---|---|
| Transporte | HTTP/1.1 em `127.0.0.1`, porta dinâmica escolhida pela engine. |
| Direção | **Sempre Java → Python.** A engine nunca chama o Java. |
| Autenticação | Token aleatório de 256 bits gerado pelo Java a cada inicialização, entregue pelo **stdin** (não por argumento nem variável de ambiente, que ficam visíveis a outros processos com mais facilidade), enviado em `Authorization: Bearer`. Comparação em tempo constante. |
| Proteção contra navegador | Validação do cabeçalho `Host` (anti DNS rebinding); sem CORS; o token impede chamadas de páginas web. |
| Handshake | A engine imprime uma linha JSON no stdout com porta, versão da engine e versão do contrato; o Java valida compatibilidade antes de usar. |
| Contrato | OpenAPI 3.1 em `contracts/engine-api/v1/`, fonte da verdade escrita à mão (D-06, decidida). Prefixo `/v1` nas rotas. |
| Operações longas | Resposta em streaming **NDJSON** (D-07, decidida) com eventos `progress`, `token`, `result`, `error`. |
| Cancelamento | O Java chama `POST /v1/operations/{id}/cancel` e fecha a conexão; a engine cancela a tarefa e interrompe a requisição ao Ollama. |
| Timeouts | Conexão, primeiro byte e inatividade de stream configuráveis; nenhum timeout "infinito". |
| Falha da engine | O Java marca operações em andamento como `FAILED(ENGINE_UNAVAILABLE)`, tenta reiniciar com backoff limitado e mostra o estado na UI. Não há reenvio automático de operações de IA. |
| Encerramento | `POST /v1/shutdown` → espera → `destroy()` → `destroyForcibly()`. |

## 8. Integração com IA

Detalhes em [ADR 0005](../adr/0005-local-first-e-integracao-ollama.md).

- `ModelProvider` define as capacidades: status, listar instalados, detalhes, baixar (com
  progresso e cancelamento quando suportado), remover, gerar/conversar (streaming), saída
  estruturada.
- Saída estruturada: o esquema JSON é enviado ao provedor quando ele suporta e a resposta é
  **sempre** validada com Pydantic na engine; falha de validação gera até N novas tentativas
  e depois erro explícito — nunca um resultado "consertado" silenciosamente.
- Contexto grande: pipelines dividem o pacote de contexto em partes, resumem e agregam
  (map-reduce), respeitando o tamanho de contexto configurado do modelo.
- **Uma inferência por vez** por padrão [D-24]: o hardware local normalmente serializa a
  execução e paralelismo apenas aumenta latência e uso de memória.
- Download de modelos: sempre iniciado pelo usuário, após exibir nome, tamanho informado pela
  fonte, origem e requisitos estimados.

## 9. Segurança

O modelo de ameaças detalhado é tarefa da Fase 01 (F01-T06). Linhas gerais:

**Ativos:** código e documentos do usuário, conversas, integridade dos arquivos do repositório,
token interno.

**Fontes de ameaça consideradas:**

1. Conteúdo não confiável: arquivos do repositório, anexos, respostas do modelo (inclui
   prompt injection).
2. Páginas web no navegador do usuário tentando alcançar serviços em `localhost`.
3. Outros usuários da mesma máquina.

**Fora do modelo:** malware já executando com os privilégios do próprio usuário (ele já tem
acesso a tudo que o DocGen tem).

**Controles reais em código:**

| Controle | Onde |
|---|---|
| Normalização de caminhos (`toRealPath`) e verificação de contenção na raiz autorizada (anti path traversal) | Java `files` |
| Não seguir links simbólicos na varredura (`NOFOLLOW_LINKS`) | Java `files` |
| Limites de quantidade de arquivos, tamanho por arquivo e tamanho total do pacote de contexto | Java `files` |
| Respeito a `.gitignore` e regras próprias de exclusão | Java `files` [D-14] |
| Exclusão de arquivos sensíveis por nome (`.env`, chaves, certificados…) e redação de segredos por padrão no conteúdo | Java `files` |
| Escrita apenas em diretórios autorizados; escrita atômica; arquivo substituído guardado como versão (ADR 0010); verificação de hash para não sobrescrever alteração concorrente | Java `files` + `documents` |
| Token interno, loopback, validação de `Host` | Java `engine` + Python `api` |
| Respostas estruturadas validadas por esquema | Python `validation` + Java ao receber |
| Nenhuma execução de comandos sugeridos pela IA; só comandos declarados pelo usuário, pelo nome, sem shell e com aprovação (ADR 0015) | Java `commands` |
| Logs sem token e sem conteúdo integral de arquivos | Java e Python |
| Teste automatizado de "sem tráfego de saída" fora do download de modelos | Testes |

A detecção de segredos é **melhor esforço**. Por isso o usuário vê a lista exata do que será
enviado ao modelo — transparência é o controle complementar.

## 10. Testes

| Nível | Java | Python |
|---|---|---|
| Unitário | JUnit 5 | Pytest |
| Persistência | Spring Boot test + H2 em diretório temporário + Flyway | — |
| Contrato | Desserializa os exemplos de `contracts/` | Valida exemplos com Pydantic; compara OpenAPI gerado pelo FastAPI com o contrato (detecção de divergência) |
| Comunicação HTTP | Engine falsa com `com.sun.net.httpserver` (JDK, sem dependência extra) | Cliente de teste do FastAPI |
| Ciclo de vida | Inicia a engine real com `FakeProvider`, testa handshake, queda e encerramento | Vigia de stdin, shutdown |
| Segurança | Path traversal, symlinks, limites, segredos, escrita não autorizada | Token ausente/inválido, `Host` inválido |
| Pipelines | — | `FakeProvider` com respostas simuladas, incluindo respostas inválidas |
| Ponta a ponta | Fluxos principais pela camada de serviços com engine real + `FakeProvider`; UI [D-21] | — |

O build falha com qualquer teste obrigatório falhando. Testes com Ollama real são marcados e
opcionais (não rodam no CI padrão).

## 11. Distribuição

- **Java:** `jpackage` com runtime gerado por `jlink`; um instalador por SO, construído no
  próprio SO (o `jpackage` não faz build cruzado) — CI com matriz Linux/Windows/macOS.
- **JavaFX:** forma de inclusão no runtime em [D-10].
- **Engine:** executável próprio por SO [D-09], incluído no instalador e localizado pelo Java
  em caminho fixo relativo à instalação.
- **Ollama:** não incluído; o DocGen detecta e orienta a instalação [D-17].
- **Modelos:** nunca incluídos; download sob demanda com consentimento.
- **Assinatura de instaladores:** [D-22] — sem assinatura, Windows e macOS exibem alertas.

## 12. Riscos principais

A matriz completa está em [matriz-de-riscos.md](../planejamento/matriz-de-riscos.md). Os três
de maior severidade para a fundação:

1. **Empacotamento** da engine Python e do JavaFX nos três SOs descoberto tarde demais (R-01).
2. **Qualidade de modelos locais** abaixo do esperado para análise arquitetural (R-02).
3. **Exfiltração ou ação indevida via prompt injection** a partir de conteúdo do repositório (R-10).
