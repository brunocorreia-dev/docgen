# Changelog — engine-api v1

## 1.0 — rascunho (2026-12-10)

Primeira versão em rascunho (F01-T07). Depende das decisões D-06 (contrato escrito à mão) e
D-07 (streaming em NDJSON), ainda abertas.

- Handshake por stdin/stdout (`handshake.md`).
- `GET /v1/health`.
- `POST /v1/shutdown`.
- `POST /v1/operations/{operation_id}/cancel`.
- Modelo de erro com códigos estáveis.
- Envelope de eventos de streaming NDJSON (`progress`, `token`, `result`, `error`), ainda sem rota
  que o utilize: as rotas de pipeline entram nas Fases 04 e 05 como versões MINOR.
