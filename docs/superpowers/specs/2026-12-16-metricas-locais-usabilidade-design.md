# DocGen — Métricas Locais de Usabilidade e Qualidade (Pré-Release)

| Campo | Valor |
|---|---|
| Data | 2026-12-16 |
| Status | Aprovado e implementado |
| Relacionados | [Visão e escopo](../../produto/visao-e-escopo.md), [Modelo de ameaças](../../arquitetura/modelo-de-ameacas.md), [ADR 0008](../../adr/0008-criptografia-em-repouso.md), [Roteiro de usabilidade](../../desenvolvimento/roteiro-usabilidade.md) |

## 1. Objetivo e garantias

Medir facilidade de uso, atrito de fluxo, confiabilidade dos modelos locais e aproveitamento dos
rascunhos gerados por IA **sem violar o princípio local-first (P1/P2)**:

- **Zero tráfego de rede:** tudo fica gravado no banco H2 cifrado local (`V4__usability_metrics.sql`).
- **Privacidade estrutural (P5):** nenhuma coluna aceita código, caminhos de disco, nomes de
  projetos, prompts ou texto livre — apenas enums estáveis, contadores, durações e nomes de modelos.
- **Transparência e controle (P6/P7):** o usuário visualiza o resumo em *Configurações → Uso e
  diagnóstico local*, inspeciona o JSON anônimo completo antes de exportar e pode limpar tudo com
  um clique.
- **Falha isolada:** erros de gravação de métrica são registrados apenas em `DEBUG` e nunca
  interrompem ações do usuário.
- **Retenção limitada:** purga automática no startup mantendo os últimos 90 dias e teto de 5.000
  eventos em `usage_event`.

## 2. Esquema e contrato

- **Flyway `V4__usability_metrics.sql`:**
  - `operation_metric` (1:1 com `operation`, `ON DELETE CASCADE`): `queue_wait_ms`, `ttft_ms`,
    `duration_ms`, `last_stage`, `retry_count`, `chunks`, cobertura de contexto (`included`,
    `excluded`, `bytes`, `truncated`, `secrets_redacted`) e métricas de inferência
    (`prompt_tokens`, `completion_tokens`, `load_duration_ms`, `tokens_per_second`).
  - `usage_event`: marcos de onboarding (`MILESTONE_REACHED`), tempos de abertura (`APP_STARTED`,
    `ENGINE_READY`, `ENGINE_RESTARTED`), qualidade (`DOC_GENERATED`, `DOC_EDITED` com razão de
    edição via `LineDiff`, `DOC_APPLIED`, `DOC_EXPORTED`, `REQ_REVIEW_DONE`,
    `REQ_SUGGESTION_ACCEPTED`, `REQ_DOC_RENDERED`) e códigos estáveis de atrito (`USER_FRICTION`).
- **Contrato `engine-api 1.4`:** campo opcional `Provenance.metrics` (`InferenceMetrics`),
  preenchido pelas pipelines que chamam o provedor de modelo, compatível com clientes 1.0–1.3.

## 3. Critérios objetivos de Go/No-Go (primeira release)

| Indicador | Meta |
|---|---|
| Startup (`APP_STARTED`) | `p50 < 4 s`, `p95 < 8 s` |
| TTFV (com Ollama instalado) | `< 5 min` sem docs externos |
| Erros internos / 413 / crashes | `0` em fluxos normais |
| Saída estruturada válida nos modelos recomendados | `>= 90%` |
| Cancelamento durante `summarizing` | `< 15%` |
| Adoção de documentos gerados | `>= 50%` aplicados/exportados, `edit_ratio < 40%` |
| Questionário SUS (teste moderado com 5–8 devs) | `>= 75 / 100` |
