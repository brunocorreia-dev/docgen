# ADR 0008 — Criptografia dos dados em repouso

| Campo | Valor |
|---|---|
| Status | Proposto |
| Data | 2026-12-16 |
| Autor | Bruno Correia |
| Decisões pendentes relacionadas | D-26 |

## Contexto

O banco H2 (ADR 0003) guarda conversas, rascunhos, versões de documentos, relatórios de análise e,
a partir da v0.2, requisitos. Até a v0.1 o arquivo `docgen.mv.db` e os backups de migração
(`backups/*.zip`) ficavam **em texto puro**. A ameaça T-21 cobria outro usuário local por meio de
permissões, mas não cobria uma cópia da pasta de dados feita por backup do sistema, sincronização
em nuvem, disco ou notebook perdido, ou suporte técnico.

O usuário priorizou, nesta ordem, segurança, facilidade de uso e usabilidade. Pedir uma senha a cada
abertura protegeria mais e custaria a facilidade de uso.

Canais avaliados (análise completa no [desenho](../superpowers/specs/2026-12-16-cripto-em-repouso-e-requisitos-design.md)):

| Canal | Situação | Decisão |
|---|---|---|
| UI ↔ backend | Mesma JVM | Nada a cifrar. |
| Backend ↔ banco | Arquivo local | **Cifrar (esta decisão).** |
| Java ↔ engine | Loopback, token de 256 bits via stdin, comparação em tempo constante, Host fixo | Sem TLS (ver alternativas). |
| Engine ↔ Ollama | Loopback HTTP sem autenticação (limite do Ollama) | Risco residual aceito, seção 6 do modelo de ameaças. |
| Ollama ↔ internet | Só download de modelo pedido pelo usuário, via HTTPS | Sem mudança. |

## Decisão

1. O banco é aberto com `CIPHER=AES` do H2: o arquivo inteiro (tabelas, índices, metadados) é
   cifrado com AES-128 em modo XTS. A chave de bloco é derivada por PBKDF2 da senha de arquivo.
2. A senha de arquivo é uma chave aleatória de 256 bits (`SecureRandom`), gerada na primeira
   execução. O usuário não digita nada.
3. A chave fica em `<dados>/keys/database.key`, com cabeçalho de versão e o nome do protetor:
   - **Windows:** selada com DPAPI no escopo do usuário, com entropia própria do DocGen e sem
     nenhuma janela de interação (`CRYPTPROTECT_UI_FORBIDDEN`).
   - **macOS e Linux:** arquivo `0600` numa pasta `0700`. Isso era provisório: desde o D-26 ([ADR 0009](0009-cofre-de-chaves-macos-linux.md)), a chave é selada pelo Keychain ou pelo Secret Service, e o arquivo `0600` só vale quando não há cofre utilizável.
4. Um banco sem cifra, de versão anterior, é convertido na partida (`ChangeFileEncryption`) depois
   de uma cópia de segurança. Se algo falhar, a cópia volta. Se der certo, a cópia e os backups de
   migração em texto puro são apagados.
5. Antes de entregar o banco ao Spring, a aplicação o abre uma vez com a chave. Se a chave faltar,
   estiver danificada, for de outra conta ou não abrir o banco, a partida para com
   `DatabaseKeyException` e uma mensagem explicativa. **Nada é alterado nem apagado.**
6. O arquivo de trace do H2 é desligado (`TRACE_LEVEL_FILE=0`), e um trace antigo é removido, porque
   podia guardar SQL em texto puro.
7. Um arquivo de chave existente nunca é sobrescrito. A criação grava um arquivo temporário e o
   publica com um link físico, que falha se o nome já existir. Uma movimentação atômica não serve,
   porque substitui o destino em todos os sistemas. Onde o sistema de arquivos não tem links
   físicos, uma movimentação simples, que também recusa um destino existente, faz o papel.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Senha digitada pelo usuário a cada abertura | Proteção maior contra malware da própria conta, mas quebra a facilidade de uso (prioridade 2) e cria o risco de perda de dados por senha esquecida. Pode virar uma opção futura. |
| TLS no loopback Java ↔ engine | Quem consegue ler o tráfego de loopback já executa código como o usuário, o que está fora do modelo de ameaças (seção 1). O token já autentica cada chamada. TLS acrescentaria certificados, rotação e dependências sem reduzir um risco do modelo. |
| Cifra adicional por coluna (AES-256-GCM) | Daria integridade autenticada por registro, mas exige conversores JPA, migração dos dados existentes e quebra buscas no banco. O arquivo inteiro já é cifrado. Adulterar o arquivo sem a chave corrompe blocos, mas não produz um conteúdo escolhido pelo atacante. |
| Chave em arquivo puro também no Windows | O DPAPI vem do sistema, não custa nada ao usuário e prende a chave à conta. |
| Keychain (macOS) e libsecret (Linux) agora | Exigem chamadas nativas específicas e um serviço de segredos ativo. Em executável não assinado, o Keychain pede autorização de novo a cada atualização. Ficou para o D-26, decidido no [ADR 0009](0009-cofre-de-chaves-macos-linux.md). |

## Consequências

**Positivas**

- Uma cópia da pasta de dados, ou só do banco ou dos backups, não revela conteúdo. No Windows nem a
  pasta inteira revela, porque a chave só abre na conta original.
  O arquivo que uma aplicação substitui no repositório também fica no banco, como versão do
  documento, e não em cópia solta ([ADR 0010](0010-arquivo-substituido-como-versao.md)).
- Atualizar a partir da v0.1 é transparente: a conversão é automática.
- O usuário não faz nada.

**Negativas / custos**

- Perder a conta Windows (perfil recriado, redefinição de senha feita por administrador) torna os
  dados irrecuperáveis. Isso é consequência da proteção e fica documentado no guia do usuário.
- A cifra não protege contra malware rodando como o próprio usuário enquanto o DocGen está aberto
  (fora do escopo do modelo de ameaças).
- AES-128-XTS não autentica os dados (sem integridade criptográfica por bloco).
- No macOS e no Linux, a proteção é tão boa quanto as permissões da pasta enquanto D-26 estiver aberto.
- `h2` passa ao escopo de compilação e `jna-platform-jpms` passa a ser uma dependência declarada
  (já vinha com o OSHI).

## Critérios de validação

- `DatabaseEncryptionTest`:
  - banco novo cifrado no disco e legível após reinício;
  - controle mostrando que, em texto puro, o marcador aparece no arquivo;
  - conversão de banco antigo com os dados mantidos;
  - backups em texto puro removidos;
  - backup pós-conversão sem texto legível;
  - chave diferente recusada sem tocar no arquivo.
- `DatabaseKeyStoreTest`:
  - chave de 256 bits estável;
  - nenhuma cópia em claro no Windows;
  - permissões `0600`/`0700` no POSIX;
  - arquivo danificado ou de outro protetor recusado e nunca substituído.
