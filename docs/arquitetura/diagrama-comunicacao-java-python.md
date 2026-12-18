# DocGen — Comunicação Java ↔ Python

| Campo | Valor |
|---|---|
| Status | **Proposto** — aguardando aprovação do autor |
| Relacionados | [Arquitetura geral §7](arquitetura-geral.md#7-comunicação-java--python), [ADR 0004](../adr/0004-python-como-servico-fastapi.md) |

O contrato formal é o OpenAPI 3.1 em [`contracts/engine-api/v1/`](../../contracts/engine-api/v1/)
(D-06 e D-07, decididas em 2026-12-10). Rotas de pipeline que aparecem nos diagramas, como
`/v1/pipelines/documentation`, são **ilustrativas** e entram no contrato nas Fases 04 e 05.

## 1. Inicialização e handshake

```mermaid
sequenceDiagram
    autonumber
    participant UI as Desktop (JavaFX)
    participant PM as Backend: gerenciador do processo
    participant PY as Engine (FastAPI)

    UI->>PM: contexto Spring iniciado
    PM->>PM: gera token (SecureRandom, 256 bits)
    PM->>PY: inicia processo (executável fixo da instalação,<br/>ambiente limpo, cwd = pasta temporária da engine)
    PM->>PY: stdin: {"token": "..."} + quebra de linha
    PY->>PY: bind 127.0.0.1:0 (porta escolhida pelo SO)
    PY-->>PM: stdout (1ª linha): {"event":"ready","port":53817,<br/>"engine_version":"x.y.z","contract_version":"1.1"}
    PM->>PM: valida JSON e compatibilidade de contrato (mesmo major)
    PM->>PY: GET /v1/health  (Authorization: Bearer token)
    PY-->>PM: 200 {"status":"ok","providers":{"ollama":"unavailable"|"ok"}}
    PM-->>UI: estado da engine = DISPONÍVEL
    Note over PM,PY: Tempo máximo de handshake configurável.<br/>Excedido → mata o processo, estado = INDISPONÍVEL,<br/>funcionalidades sem IA seguem funcionando.
```

Por que o **token vai pelo stdin**: argumentos de linha de comando são visíveis para outros
usuários da máquina em vários SOs (lista de processos); variáveis de ambiente são menos
expostas, mas ainda legíveis em alguns cenários. O stdin é um canal privado entre pai e filho.

Por que a **engine escolhe a porta**: se o Java escolhesse uma porta livre e a repassasse,
outra aplicação poderia ocupá-la entre a escolha e o uso (condição de corrida). Com porta 0, o
SO garante a porta e a engine informa qual recebeu.

## 2. Operação com streaming (ex.: gerar README)

```mermaid
sequenceDiagram
    autonumber
    participant UI as Desktop
    participant OP as Backend: operations
    participant FG as Backend: files (guardião)
    participant DB as H2
    participant CL as Backend: engine client
    participant PY as Engine
    participant OL as Ollama

    UI->>OP: gerarDocumento(projeto, README)
    OP->>DB: INSERT operation (PENDING)
    OP->>FG: montarPacoteDeContexto(projeto, política)
    FG->>FG: inventário · .gitignore · exclusões · limites ·<br/>filtro de segredos · sem symlinks
    FG-->>OP: pacote + relatório (incluídos / excluídos e motivo)
    OP-->>UI: mostra relatório de contexto (transparência)
    OP->>DB: UPDATE operation (RUNNING)
    OP->>CL: POST /v1/pipelines/documentation (operation_id, modelo, pacote)
    CL->>PY: HTTP + Bearer token
    PY->>OL: /api/chat (stream)
    loop eventos NDJSON
        OL-->>PY: tokens
        PY-->>CL: {"type":"progress"|"token", ...}
        CL-->>OP: evento
        OP-->>UI: atualiza progresso (fora da thread JavaFX → Platform.runLater)
    end
    PY->>PY: valida saída estruturada (Pydantic)
    PY-->>CL: {"type":"result","payload":{...},"prompt_version":"..."}
    CL-->>OP: resultado
    OP->>OP: valida o resultado também no Java (esquema do contrato)
    OP->>DB: salva resultado + rascunho do documento (versão N)
    OP->>DB: UPDATE operation (SUCCEEDED)
    OP-->>UI: rascunho disponível para revisão
    Note over UI,FG: Nada foi escrito no repositório.<br/>Escrita só ocorre no fluxo 4, com aprovação.
```

Eventos de stream (proposta, um JSON por linha):

| `type` | Conteúdo |
|---|---|
| `progress` | etapa, percentual quando conhecido |
| `token` | fragmento de texto (chat e geração) |
| `result` | carga final validada, versão do prompt, modelo e parâmetros usados |
| `error` | código estável (ex.: `PROVIDER_UNAVAILABLE`, `MODEL_NOT_FOUND`, `OUTPUT_INVALID`, `CANCELLED`), mensagem sem dados sensíveis |

## 3. Cancelamento

```mermaid
sequenceDiagram
    autonumber
    participant UI as Desktop
    participant OP as Backend: operations
    participant CL as Backend: engine client
    participant PY as Engine
    participant OL as Ollama

    UI->>OP: cancelar(operation_id)
    OP->>CL: POST /v1/operations/{id}/cancel
    CL->>PY: requisição autenticada
    PY->>PY: cancela a tarefa asyncio da operação
    PY->>OL: fecha a conexão de streaming
    PY-->>CL: evento final {"type":"error","code":"CANCELLED"}
    CL->>CL: fecha a conexão do stream (garantia, mesmo sem resposta)
    OP->>OP: estado = CANCELLED (persistido)
    OP-->>UI: operação cancelada
```

O cancelamento de **download de modelo** depende do comportamento do Ollama ao fechar a
conexão; isso será verificado em spike (F05) antes de ser prometido na interface.

## 4. Escrita autorizada de documento no repositório

Não envolve a engine; está aqui porque fecha o ciclo da operação.

```mermaid
sequenceDiagram
    autonumber
    participant UI as Desktop
    participant DC as Backend: documents
    participant FG as Backend: files

    UI->>DC: aplicarNoRepositório(documento, versão N)
    DC->>FG: lerEstadoAtual(destino)  → hash H0 (ou inexistente)
    DC-->>UI: diferença entre arquivo atual e versão N
    UI->>UI: usuário revisa e confirma explicitamente
    UI->>DC: confirmar(documento, versão N, H0)
    DC->>FG: escrever(destino, conteúdo, hashEsperado=H0)
    FG->>FG: valida: projeto permite escrita · destino dentro da raiz ·<br/>sem symlink no caminho · hash atual == H0
    DC->>DC: guarda o arquivo existente como versão (banco cifrado, ADR 0010)
    FG->>FG: escrita atômica (temp + move)
    FG-->>DC: ok / conflito (arquivo mudou) / negado
    DC-->>UI: resultado
```

## 5. Falha e reinício da engine

```mermaid
sequenceDiagram
    autonumber
    participant PM as Backend: gerenciador do processo
    participant OP as Backend: operations
    participant PY as Engine
    participant UI as Desktop

    PY--xPM: processo termina inesperadamente
    PM->>OP: engine caiu
    OP->>OP: operações RUNNING → FAILED(ENGINE_UNAVAILABLE)
    PM-->>UI: estado = REINICIANDO
    loop até N tentativas, backoff exponencial
        PM->>PY: novo processo + novo token + handshake
    end
    alt sucesso
        PM-->>UI: estado = DISPONÍVEL (operações falhas NÃO são reenviadas)
    else esgotou tentativas
        PM-->>UI: estado = INDISPONÍVEL + ação "tentar novamente" e acesso ao log
    end
```

## 6. Encerramento

```mermaid
sequenceDiagram
    autonumber
    participant UI as Desktop
    participant PM as Backend: gerenciador do processo
    participant PY as Engine

    UI->>PM: Application.stop() → fecha contexto Spring
    PM->>PY: POST /v1/shutdown (autenticado)
    PY->>PY: cancela operações em andamento, encerra servidor
    PY-->>PM: processo termina
    alt não terminou no prazo
        PM->>PY: destroy()  (sinal de término)
        PM->>PY: destroyForcibly() após novo prazo
    end
    Note over PM,PY: Se a JVM morrer abruptamente, o stdin da engine<br/>recebe EOF e a engine se encerra sozinha (funciona nos três SOs).
```
