# DocGen — Diagrama de Componentes

| Campo | Valor |
|---|---|
| Status | **Proposto** — aguardando aprovação do autor |
| Relacionados | [Arquitetura geral](arquitetura-geral.md), [Comunicação Java–Python](diagrama-comunicacao-java-python.md) |

Os diagramas usam Mermaid (renderizado nativamente pelo GitHub). Componentes marcados
como *pós-MVP* dependem da decisão [D-03](decisoes-pendentes.md#d-03).

## 1. Visão de contexto

```mermaid
flowchart LR
    user([Usuário])
    subgraph maquina["Máquina do usuário"]
        app["Aplicação DocGen<br/>(JVM: JavaFX + Spring Boot)"]
        engine["Engine DocGen<br/>(Python + FastAPI)"]
        ollama["Ollama<br/>(instalado pelo usuário)"]
        repo[("Repositórios locais<br/>(somente leitura por padrão)")]
        data[("Pasta de dados DocGen<br/>H2 + documentos + anexos")]
    end
    registry["Registro de modelos<br/>(internet)"]

    user --> app
    app -- "lê / escreve com autorização" --> repo
    app -- "lê / escreve" --> data
    app -- "HTTP 127.0.0.1 + token" --> engine
    engine -- "HTTP 127.0.0.1:11434" --> ollama
    ollama -. "somente download de modelo<br/>autorizado pelo usuário" .-> registry
```

Fronteiras de confiança:

- Tudo que vem de `repo`, de anexos e das respostas do `ollama` é **dado não confiável**.
- A engine **não** tem seta para `repo` nem para `data`: ela só recebe dados via HTTP do Java.

## 2. Componentes internos

```mermaid
flowchart TB
    subgraph jvm["JVM — Aplicação DocGen"]
        direction TB
        subgraph desktop["docgen-desktop (JavaFX)"]
            launcher["Launcher / ciclo de vida<br/>(inicia e fecha o contexto Spring)"]
            views["Views<br/>Painel · Projetos · Análise · Documentos<br/>Chat · IA · Histórico · Configurações"]
            vms["ViewModels<br/>(estado observável)"]
            views --> vms
        end

        subgraph backend["docgen-backend (Spring Boot, sem servidor web — D-01)"]
            direction TB
            appsvc["Serviços de aplicação<br/>(fronteira pública para o desktop)"]
            workspace["workspace<br/>projetos e configuração"]
            files["files — Guardião de arquivos<br/>política de caminhos · inventário · .gitignore<br/>exclusões · limites · filtro de segredos<br/>pacote de contexto · escrita autorizada"]
            ops["operations<br/>fila · estados · cancelamento · histórico"]
            docs["documents<br/>rascunhos · versões · revisão · exportação"]
            chat["chat<br/>conversas e mensagens"]
            aim["aimanagement<br/>hardware · preferências de modelo"]
            settings["settings"]
            reqarch["requirements · architecture<br/>(pós-MVP)"]
            subgraph enginepkg["engine"]
                pm["Gerenciador do processo Python<br/>início · handshake · health · reinício · encerramento"]
                client["Cliente da engine<br/>java.net.http · NDJSON · timeouts"]
            end
            persist["Persistência<br/>Spring Data · Flyway"]
        end
        h2[("H2 (arquivo)")]
    end

    subgraph py["Processo Python — docgen-ai (FastAPI)"]
        direction TB
        api["api /v1<br/>token · validação de Host"]
        runtime["runtime<br/>handshake · registro de operações<br/>cancelamento · vigia de stdin"]
        pipelines["pipelines<br/>análise de código · documentação · chat<br/>(requisitos · arquitetura: pós-MVP)"]
        analyzers["analyzers<br/>linguagens · manifestos · dependências"]
        prompts["prompts (versionados)"]
        validation["validation<br/>saída estruturada"]
        docx["documents<br/>extração de texto de anexos"]
        subgraph providers["providers"]
            iface["ModelProvider (interface)"]
            ollamaP["OllamaProvider"]
            fakeP["FakeProvider (testes)"]
            iface --- ollamaP
            iface --- fakeP
        end
        api --> runtime --> pipelines
        pipelines --> analyzers
        pipelines --> prompts
        pipelines --> validation
        pipelines --> docx
        pipelines --> iface
    end

    ollama["Ollama"]
    fs[("Repositório do usuário")]
    datadir[("Pasta de dados")]

    launcher --> appsvc
    vms --> appsvc
    appsvc --> workspace & files & ops & docs & chat & aim & settings
    appsvc -.-> reqarch
    ops --> client
    aim --> client
    chat --> ops
    docs --> ops
    ops --> files
    pm --> client
    workspace & ops & docs & chat & aim & settings --> persist --> h2
    files --> fs
    docs --> datadir
    files --> datadir
    client -- "HTTP 127.0.0.1" --> api
    pm -- "stdin: token<br/>stdout: handshake" --> runtime
    ollamaP -- "HTTP 127.0.0.1:11434" --> ollama
```

## 3. Dependências entre componentes

Regras que a estrutura de build deve impor:

| De | Pode depender de | Não pode depender de |
|---|---|---|
| `docgen-desktop` | `docgen-backend` (serviços de aplicação), JavaFX | Detalhes internos de persistência, cliente da engine |
| `docgen-backend` | Spring Boot, H2, Flyway, JDK HttpClient | JavaFX, `docgen-desktop` |
| `docgen-ai` | FastAPI, Pydantic, bibliotecas de extração/análise | H2, sistema de arquivos do usuário, código Java |
| Java ↔ Python | Somente `contracts/engine-api/v1` | Tipos internos um do outro |

Ordem de construção imposta pelas dependências:

```mermaid
flowchart LR
    contracts["contracts (v1)"] --> engineClient["backend: engine client"]
    contracts --> engineApi["docgen-ai: api"]
    persistence["backend: persistência"] --> workspace["backend: workspace"]
    files["backend: files"] --> ops["backend: operations"]
    workspace --> ops
    engineClient --> ops
    providers["docgen-ai: providers"] --> pipelines["docgen-ai: pipelines"]
    engineApi --> pipelines
    ops --> ui["desktop: telas de operações"]
    workspace --> uiw["desktop: telas de projeto"]
```
