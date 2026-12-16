# Criptografia em repouso, uso imediato e Engenharia de Requisitos (v0.2) — desenho

| Campo | Valor |
|---|---|
| Data | 2026-12-16 |
| Autor | Bruno Correia |
| Prioridades (do autor) | 1º segurança · 2º facilidade de uso · 3º usabilidade |
| Entrega | um único PR, revisado pelo autor no fim |

## 1. Intenção

Tornar o DocGen utilizável hoje pelo próprio autor, fechar a principal lacuna de segurança (dados em
disco sem cifra) e entregar a primeira feature pós-MVP do roadmap: Engenharia de Requisitos (EP-13).
O autor chamou essa feature de "v1.1". No roadmap do projeto ela é a v0.2, e é esse número que usamos.

## 2. Análise de segurança: o que muda e o que não muda

| Canal / dado | Hoje | Decisão |
|---|---|---|
| UI ↔ backend | Mesma JVM | Nada a fazer. |
| Backend ↔ H2 (conversas, rascunhos, relatórios) | Arquivo `docgen.mv.db` **sem cifra** | **Cifrar** (seção 3). |
| Backups de migração (`backups/*.zip`) | Cópias sem cifra | Passam a ser cópias do banco cifrado; os antigos, sem cifra, são apagados depois da conversão. |
| Arquivo de trace do H2 | Pode registrar SQL | `TRACE_LEVEL_FILE=0` e remoção de `docgen.trace.db`. |
| Java ↔ engine | Loopback, token de 256 bits via stdin, `hmac.compare_digest`, Host fixo, corpo ≤ 1 MiB | Mantido sem TLS: quem lê o loopback já roda como o usuário, caso fora do modelo de ameaças. Justificar no ADR. |
| Engine ↔ Ollama | Loopback HTTP, sem autenticação (limite do Ollama) | Documentar como risco residual. |
| Ollama ↔ internet | Só downloads de modelo pedidos pelo usuário, via HTTPS | Sem mudança. |
| Escrita no repositório | `AuthorizedWriter` com diff e confirmação | Sem mudança. |
| Logs | Mascarados | Sem mudança; documentar que não guardam conteúdo. |

## 3. Criptografia em repouso

- **Cifra:** a do arquivo inteiro no H2 (`CIPHER=AES`; AES-128 em modo XTS, chave derivada por
  PBKDF2 a partir da senha de arquivo). Cobre tabelas, índices e metadados.
- **Chave:** 32 bytes de `SecureRandom`, gerados na primeira execução, em hexadecimal, usados como
  senha de arquivo. O usuário não digita nada, o que atende à facilidade de uso.
- **Proteção da chave:** arquivo `<dados>/keys/database.key` com cabeçalho de versão e protetor:
  - **Windows:** DPAPI (`Crypt32Util.cryptProtectData`, do `jna-platform` que já vem com o OSHI),
    com entropia fixa e `CRYPTPROTECT_UI_FORBIDDEN`. A chave só abre para o mesmo usuário Windows.
  - **macOS/Linux (provisório):** arquivo `0600` numa pasta `0700`. Isso é mais fraco que um cofre
    do sistema e fica registrado como decisão pendente nova (Keychain e libsecret).
- **Banco já existente sem cifra:** é convertido na partida com `org.h2.tools.ChangeFileEncryption`,
  depois de uma cópia de segurança temporária. Se a conversão falhar, a cópia volta. Se der certo, a
  cópia e os backups antigos sem cifra são apagados.
- **Chave ilegível** (outro usuário, perfil recriado): a aplicação não abre o banco, mostra uma
  mensagem clara e **nunca** apaga dados por conta própria.
- **Fora de escopo, com justificativa no ADR:** cifra adicional por coluna (AES-256-GCM). Daria
  integridade autenticada, mas exige migração de dados e conversores, com risco desproporcional
  para o ganho dentro do modelo de ameaças.

## 4. Facilidade de uso: rodar hoje

- Guia `docs/usuario/rodar-hoje.md` com dois caminhos. (a) `.msi` do CI da `main`, com conferência
  do SHA-256. (b) Rodar a partir do código: JDK 21 e `uv`, `uv sync` e `mvnw`.
- Passo do Ollama: iniciar e baixar um modelo pelo próprio DocGen.

## 5. Feature v0.2: Engenharia de Requisitos

1. **Cadastro:** tabela `requirement` (migração V3), com código `REQ-001` sequencial por projeto,
   título, descrição, categoria (`FUNCTIONAL`, `NON_FUNCTIONAL`, `CONSTRAINT`, `BUSINESS_RULE`),
   prioridade MoSCoW (`MUST`, `SHOULD`, `COULD`, `WONT`) e status (`DRAFT`, `APPROVED`). Serviço com
   CRUD e tela no desktop.
2. **REQUIREMENTS.md determinístico:** gerado a partir da tabela, sem IA. Entra no sistema de
   documentos como `DocumentKind.REQUIREMENTS`, com a fonte de versão nova `RENDERED`, e reaproveita
   o fluxo de diff, confirmação e aplicação no repositório. A V3 recria os CHECKs de `document.kind`
   e de `document_version.source`.
3. **Revisão por IA:** endpoint novo `/v1/pipelines/requirements-review` (contrato 1.3, MINOR).
   - Entrada: requisitos e, opcionalmente, o contexto do projeto.
   - Saída estruturada e validada com Pydantic: `findings[]` com `kind` (`inconsistency`, `gap`,
     `ambiguity`, `duplicate`), os códigos envolvidos, a descrição e, opcionalmente, um
     `suggested_requirement`, mais um `summary`.
   - O resultado é guardado no banco, que é cifrado.
4. **Sugestões com aprovação:** cada sugestão tem o botão "Adicionar como requisito", que cria o
   requisito em `DRAFT`. Nada entra sem clique.

## 6. Ordem de execução

1. Linha de base: testes Python (287 ok) e Java.
2. Criptografia em repouso, com testes: banco novo cifrado, banco antigo convertido, backup sem
   texto puro, chave errada recusada, DPAPI no Windows.
3. ADR 0008 e atualização do modelo de ameaças.
4. Guia "rodar hoje".
5. Requisitos: V3, serviço, REQUIREMENTS.md, contrato 1.3 e engine, UI, testes.
6. Verificação completa (ruff, mypy, pytest, `mvnw verify`) e PR único.
