# Changelog — engine-api v1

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
