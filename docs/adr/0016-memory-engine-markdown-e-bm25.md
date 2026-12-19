# ADR 0016 — Memory Engine com Markdown, H2 e busca BM25

| Campo | Valor |
|---|---|
| Status | **Aceito** (2026-12-19) |
| Data | 2026-12-19 |
| Autor | Bruno Correia |
| Decisões relacionadas | D-39, D-40, D-41 |

## Contexto

O DocGen precisa de memória persistente (global, projeto, decisões, operacional) independente da
interface e do Obsidian estar aberto. O usuário pode conectar um vault existente, que contém notas
pessoais que o DocGen não deve alterar. O pedido exige busca lexical primeiro e proíbe embeddings
sem justificativa.

## Decisão

1. **Provedores:** SPI `MemoryProvider`. Primeiro provedor: `MarkdownVaultProvider` (arquivos
   Markdown no vault). Sem vault, as notas ficam no H2 cifrado (provedor interno); conectar um vault
   depois exporta as notas para ele.
2. **Escopo:** o DocGen lê e escreve só em `Vault/DocGen/` (`Global/`, `Projects/`, `Agents/`,
   `Sessions/`). Outras pastas do vault só por opt-in explícito e somente leitura.
3. **Formato:** frontmatter com `docgen_id`, `category`, `project`, `source`, `created`,
   `updated`, `docgen_hash`, `docgen_managed`. Escrita atômica. Se o hash não bate (o usuário editou
   a nota), o DocGen não sobrescreve: cria uma proposta.
4. **Busca:** índice lexical BM25 próprio em tabelas do H2, atualizado de forma incremental.
5. **Confiança:** conteúdo de memória é dado não confiável; entra no contexto dos modelos sempre
   delimitado e nunca altera políticas, ferramentas ou permissões.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Lucene | Dependência grande para o volume esperado (milhares de notas). |
| `FULLTEXT` do H2 | Sem controle de ranking e acoplado a gatilhos internos do H2. |
| Embeddings e banco vetorial | Sem necessidade demonstrada; custo de modelo e infraestrutura. Fica como extensão futura. |
| Memória só no vault | O DocGen precisa funcionar sem vault. |

## Consequências

**Positivas**

- Funciona sem Obsidian e sem vault; notas legíveis por pessoas quando há vault.
- Notas do usuário fora de `DocGen/` ficam intocadas.

**Negativas / custos**

- Índice próprio para manter e testar (tokenização, acentos, ranking).
- Vaults sincronizados (iCloud, Dropbox, Syncthing) podem gerar conflitos; detectados por hash.

## Critérios de validação

- Teste: nota fora de `DocGen/` nunca é lida sem opt-in nem escrita.
- Teste: nota editada pelo usuário não é sobrescrita.
- Teste: ranking BM25 esperado num conjunto fixo de notas, com acentos.
