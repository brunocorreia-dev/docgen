# Contratos

Contratos de comunicação entre a aplicação Java e a engine Python. São a **fonte da verdade**
da integração: nenhum lado depende de tipos internos do outro (ADR 0001, ADR 0004).

| Contrato | Versão | Status |
|---|---|---|
| [`engine-api/v1`](engine-api/v1/) | 1.2 | Vigente (D-06 e D-07 decididas em 2026-12-10; 1.1 acrescenta a rota de eco da F04; 1.2, modelos e pipelines da F05) |

## Regras

- Escrito à mão em OpenAPI 3.1 (D-06); sem geração de código.
- Exemplos em `examples/` são usados pelos testes de contrato dos dois lados (F04).
- Versão `MAJOR.MINOR`: MAJOR muda o prefixo da rota e quebra compatibilidade; MINOR só acrescenta
  campos opcionais ou rotas. Toda mudança entra no `CHANGELOG.md` da versão.
- Identificadores, campos e mensagens em inglês (D-18).
