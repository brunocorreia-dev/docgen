# Changelog — engine-api v1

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
