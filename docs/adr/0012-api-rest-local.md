# ADR 0012 — API REST local com Spring Web MVC

| Campo | Valor |
|---|---|
| Status | **Aceito** (2026-12-19) |
| Data | 2026-12-19 |
| Autor | Bruno Correia |
| Revoga | D-01 (decisão 5 do [ADR 0002](0002-desktop-javafx-com-spring-boot.md)) |
| Decisões relacionadas | D-29, D-31, D-33, D-34 |

## Contexto

D-01 removeu Spring Web e Spring Security, e o `pom.xml` raiz proíbe servidores embutidos pelo
`maven-enforcer-plugin`. A GUI Web precisa de uma API REST e de eventos em tempo real. Uma API em
`127.0.0.1` é alcançável por qualquer página aberta no navegador (DNS rebinding, CSRF) e por outros
usuários da máquina, e o `EventSource` do navegador não envia cabeçalhos personalizados.

## Decisão

1. **Servidor:** Spring Web MVC com Tomcat embutido e threads virtuais, **somente** no modo
   servidor (`docgen serve`, `docgen ui`), no módulo `docgen-api`. Os comandos da CLI continuam sem
   servidor web. A proibição do enforcer sai do `pom.xml` raiz e passa a valer para o
   `docgen-backend` e o `docgen-cli`.
2. **Endereço:** `127.0.0.1` por padrão; outro endereço só por configuração explícita, com aviso.
3. **Autenticação (filtro próprio, sem Spring Security):**
   - CLI em modo cliente: `Authorization: Bearer <token>`, lido do arquivo de descoberta (ADR 0013).
   - GUI: `docgen ui` abre `http://127.0.0.1:<porta>/#code=<código>`; a GUI troca o código de uso
     único e curta validade por um cookie `HttpOnly; SameSite=Strict` em `POST /api/v1/session`.
   - Validação de `Host` (só `127.0.0.1`, `localhost` ou `[::1]` com a porta certa) em toda
     requisição e de `Origin` nos métodos que alteram estado; sem CORS.
   - Comparação de segredos em tempo constante, como na engine.
4. **Contrato:** OpenAPI 3.1 escrito à mão em `docs/api/openapi.yaml`, com exemplos. É a fonte da
   verdade. Dois testes no `docgen-api`: rotas do contrato ↔ controladores; exemplos e respostas
   reais ↔ esquemas. Sem springdoc e sem geração de código Java.
5. **Convenções:** prefixo `/api/v1`, `camelCase`, UUIDs, ISO 8601 em UTC, erros em Problem Details
   (RFC 9457), paginação por cursor. Detalhes em `docs/api/api-conventions.md`.
6. **Tempo real:** Server-Sent Events em `GET /api/v1/events`, com envelope único
   `{id, type, timestamp, taskId, executionId, payload}`, persistência limitada e replay por
   `Last-Event-ID`. Sem WebSocket. NDJSON continua só entre Java e engine (D-07).

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Spring WebFlux (Netty) | O Core é bloqueante (JPA, arquivos, `HttpClient`); MVC com threads virtuais atende SSE sem o modelo reativo. |
| Servidor HTTP do JDK | Obrigaria reimplementar roteamento, validação, serialização e tratamento de erros. |
| Spring Security | Mais superfície e configuração do que um token único e um cookie exigem; reavaliar se houver multiusuário. |
| springdoc gerando o contrato | O contrato passaria a seguir o código; o Frontend precisa de um contrato estável escrito antes. |
| WebSocket | Nenhum fluxo exige mensagens do navegador para o servidor em tempo real. |

## Consequências

**Positivas**

- A GUI consome a mesma API que a CLI usa em modo cliente.
- O contrato muda só por decisão explícita, com histórico.

**Negativas / custos**

- Uma porta local aberta enquanto o servidor roda: nova fronteira de confiança (B7 do modelo de
  ameaças), com testes de segurança próprios.
- O contrato escrito à mão exige disciplina e os testes de conformidade.

## Critérios de validação

- Enforcer: Spring Web, Tomcat e Jetty proibidos fora do `docgen-api`.
- Testes de segurança: requisição sem token → 401; `Host` estranho → 403 antes de qualquer
  processamento; `Origin` estranho em `POST` → 403; código de lançamento reutilizado → 401.
- Testes de conformidade do contrato verdes no CI.
