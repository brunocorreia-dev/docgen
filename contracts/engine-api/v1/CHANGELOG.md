# Changelog — engine-api v1

## 1.7 (2026-12-22)

Versão MINOR da fase B7.3: só acrescenta; clientes da 1.0 a 1.6 continuam compatíveis.

- Agentes que trabalham depois da última etapa do plano (D-49), com o mesmo pedido (`AgentStepRequest`)
  e as regras dos outros passos:
  - `POST /v1/agents/reviewer/step`: chamadas de ferramenta **ou** uma revisão (`ProposedReview`), com
    achados e sem veredito. O veredito é calculado pelo Java a partir dos achados.
  - `POST /v1/agents/debugger/step`: chamadas de ferramenta **ou** um diagnóstico (`Diagnosis`): a causa
    provável e, quando mudar arquivos do projeto resolve, uma correção no formato de uma etapa de plano.
  - `POST /v1/agents/documenter/step`: chamadas de ferramenta **ou** um conjunto de alterações, com as
    regras do Executor.
- `POST /v1/agents/memory/notes`: de 0 a 3 notas propostas a partir de uma tarefa terminada. Uma única
  chamada, sem ferramentas.
- `AgentContextItem.kind` ganha `change` (o que mudou num arquivo, como diff) e `check` (uma verificação
  e o fim da sua saída).
- `ExecutorStepRequest`: `step_number` e `total_steps` vão até 1000, porque uma correção acrescenta
  etapas à execução além das 50 de um plano.

## 1.6 (2026-12-22)

Versão MINOR da fase B7.2: só acrescenta; clientes da 1.0 a 1.5 continuam compatíveis.

- Agentes: `POST /v1/agents/executor/step` executa **um** passo do Executor (D-36, D-48) sobre uma etapa
  do plano aprovado. A resposta (`ExecutorStepResult`) traz de 1 a 3 chamadas de ferramenta **ou** um
  conjunto de alterações (`ProposedChangeSet`), nunca os dois.
- Uma alteração cria um arquivo (`content`), modifica (`edits`, pares `find`/`replace`) ou remove. A
  modificação é por trecho porque o modelo lê os arquivos com os segredos trocados por `[REDACTED]`:
  devolver o arquivo inteiro gravaria esse texto no lugar do segredo.
- O conjunto é uma proposta: a engine não escreve, não confere caminhos e não sabe se foi aprovado.
- Saída estruturada: quando a resposta do modelo quebra uma regra do contrato (por exemplo, `edits`
  numa criação), o pedido de correção passa a dizer qual regra, e não só `value_error`.

## 1.5 (2026-12-22)

Versão MINOR da fase B7.1: só acrescenta; clientes da 1.0 a 1.4 continuam compatíveis.

- Agentes: `POST /v1/agents/planner/step` executa **um** passo do Planner (D-37, D-47). A resposta
  (`PlannerStepResult`) traz de 1 a 3 chamadas de ferramenta **ou** o plano, nunca os dois. No último
  passo (`steps_left: 1`), o modelo só recebe o esquema do plano.
- A engine não guarda nada entre passos, não executa ferramenta e não decide quais são permitidas: ela
  devolve o que o modelo pediu, e o Java confere.
- `context` leva tudo o que foi reunido (mapa, trechos, notas, plano anterior, resultados de
  ferramenta) como dados não confiáveis, entre marcadores aleatórios. Só `request` e `feedback`, que o
  usuário escreveu, são instruções.
- O passo precisa caber na janela de contexto, por uma fórmula descrita na rota para que os dois lados
  façam a mesma conta. O que não cabe termina em `VALIDATION_ERROR`, sem corte silencioso.
- Processo: a engine ignora `SIGINT` (o Ctrl+C do terminal) e continua encerrando com EOF no stdin,
  `POST /v1/shutdown` ou `SIGTERM`. O cancelamento de uma operação passa a ser sempre decidido pelo
  Java (`handshake.md`, seção 1).

## 1.4 (2026-12-16)

Versão MINOR: só acrescenta; clientes da 1.0 a 1.3 continuam compatíveis.

- `Provenance`: campo opcional `metrics` (`InferenceMetrics`) preenchido pelas pipelines que
  chamam o provedor de modelo (`inference-test`, `code-analysis`, `documents`, `chat` e
  `requirements-review`), permitindo medir `prompt_tokens`, `completion_tokens`, `load_duration_ms`
  e `tokens_per_second` localmente sem novas rotas.

Correções da auditoria técnica que entram nesta versão, sem campo novo nem removido:

- Chat: o prompt passa a `chat-v2`; os arquivos do projeto saem da mensagem `system` e vão numa
  mensagem `user` própria, como dados não confiáveis, para que instruções escritas no repositório
  não tenham a autoridade das regras do sistema.
- Geração: a engine pede ao Ollama no máximo os tokens que ainda cabem na janela de contexto
  (`num_predict`) e para de ler uma resposta que passa de 400.000 caracteres (o texto é cortado
  ali), para que um modelo preso em repetição não esgote a memória da engine nem a do Java.
- Revisão de requisitos: requisitos que não cabem na janela de contexto terminam em
  `VALIDATION_ERROR`, em vez de chegarem ao modelo truncados; títulos, descrições e o nome do
  projeto são saneados como os arquivos do contexto.
- Análise de código: `analyzed_files` lista só os arquivos cujos resumos chegaram à síntese.
- Guarda de segurança: requisições com `Host`, `Authorization` ou `Content-Length` repetidos são
  recusadas.
- Rotas síncronas de modelos: o Ollama tem 8 s para responder, abaixo dos 10 s que o Java espera
  pela engine; um Ollama lento chega ao Java como `TIMEOUT` da engine.
- `GET /v1/health`: um serviço na porta do Ollama que responde algo que não é JSON aparece como
  Ollama indisponível, em vez de erro 500.

## 1.3 (2026-12-16)

Versão MINOR da v0.2: só acrescenta; clientes da 1.0 a 1.2 continuam compatíveis.

- Pipeline `POST /v1/pipelines/requirements-review` (EP-13): recebe os requisitos do projeto e
  devolve `RequirementsReviewResult`, com resumo e achados (`inconsistency`, `gap`, `ambiguity`,
  `duplicate`), cada um com os códigos envolvidos e, opcionalmente, um `suggested_requirement`.
  Códigos citados pelo modelo que não estão na requisição são descartados.
- Requisitos são enviados ao modelo como dados não confiáveis, entre marcadores aleatórios.

## 1.2 (2026-12-11)

Versão MINOR da Fase 05: só acrescenta; clientes da 1.0 e da 1.1 continuam compatíveis.

- Handshake: campo opcional `ollama_url` em `HandshakeInput`, restrito a loopback (D-23); padrão
  `http://127.0.0.1:11434`. Endereço fora de loopback termina em `failed`.
- `GET /v1/health`: `providers.ollama` passa a refletir o Ollama real; `status` é `ok` quando ele
  responde.
- Modelos: `GET /v1/models`, `POST /v1/models/details`, `POST /v1/models/delete` e
  `POST /v1/models/pull` (NDJSON com progresso e cancelamento). Respostas `ProviderUnavailable`
  (503) e `ModelNotFound` (404).
- Pipelines: `POST /v1/pipelines/inference-test` (métricas medidas pelo provedor),
  `POST /v1/pipelines/code-analysis` (fatos determinísticos + narrativa do modelo, map-reduce),
  `POST /v1/pipelines/documents` (README e ARCHITECTURE) e `POST /v1/pipelines/chat` (sem estado,
  sem ferramentas).
- `ContextPackage`: arquivos já lidos e filtrados pelo Java (D-05).
- Evento `progress` com estágio `waiting_for_model` ao menos a cada 10 s enquanto o modelo não
  responde, para o timeout de inatividade do Java só disparar com a engine travada.
- Resposta reutilizável `OperationAlreadyRunning` (409) nas novas rotas de operação.
- Exemplos novos: `model-*.json`, `error-provider-unavailable.json`,
  `handshake-input-ollama.json`, `inference-test-request.json`, `code-analysis-request.json`,
  `document-request.json`, `chat-request.json` e `stream-events-{pull,inference-test,code-analysis,document,chat}.ndjson`.

## 1.1 (2026-12-10)

Versão MINOR da Fase 04: só acrescenta; um cliente da 1.0 continua compatível.

- `POST /v1/pipelines/echo`: pipeline de diagnóstico sem modelo, usada pelo esqueleto ponta a
  ponta (D-04) e pelo teste de comunicação. Esquemas `EchoRequest` e `EchoResult`.
- Código de erro `OPERATION_ALREADY_RUNNING` (409).
- Respostas `PayloadTooLarge` (413, corpo acima de 1 MiB) e `ValidationFailed` (422), ambas com o
  código `VALIDATION_ERROR`. A 422 também vale para o cancelamento com `operation_id` que não é UUID.
- Exemplos: `echo-request.json`, `stream-events-echo.ndjson`,
  `error-operation-already-running.json`, `error-validation.json`.

## 1.0 (2026-12-10)

Primeira versão (F01-T07). Contrato escrito à mão como fonte da verdade (D-06) e streaming em
NDJSON (D-07), ambas decididas em 2026-12-10.

- Handshake por stdin/stdout (`handshake.md`).
- `GET /v1/health`.
- `POST /v1/shutdown`.
- `POST /v1/operations/{operation_id}/cancel`.
- Modelo de erro com códigos estáveis.
- Envelope de eventos de streaming NDJSON (`progress`, `token`, `result`, `error`), ainda sem rota
  que o utilize: as rotas de pipeline entram nas Fases 04 e 05 como versões MINOR.
