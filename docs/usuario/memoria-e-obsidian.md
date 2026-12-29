# Memória e Obsidian

A memória guarda o que vale lembrar entre uma tarefa e outra: decisões, convenções, problemas conhecidos. Os
agentes a consultam ao planejar. Funciona sem IA e sem o Obsidian.

## 1. Escrever e achar

```bash
docgen memory add --category=CONVENTION --title="Nomes de teste" --body="Em inglês, no presente."
docgen memory add --project=horta --category=DECISION --title="Chuva" --body-file=decisao.md
docgen memory search "nomes de teste"
docgen memory list --project=horta
docgen memory show <nota>
docgen memory edit <nota> --body="Texto novo."
```

| Vale para | Categorias |
|---|---|
| Todos os projetos | `PREFERENCE`, `PRINCIPLE`, `CONVENTION` |
| Um projeto (`--project`, ou o da pasta atual) | `OBJECTIVE`, `STACK`, `ARCHITECTURE`, `CONTEXT`, `DECISION` |
| Qualquer um dos dois | `PROGRESS`, `PROBLEM`, `SESSION` |

A busca é por palavras. Uma nota curta, com um assunto só e um título claro, é mais fácil de achar.

## 2. O que os agentes propõem

No fim de uma tarefa, um agente pode propor notas. Elas só valem depois que você aprova:

```bash
docgen memory list --pending
docgen memory approve <nota>
docgen memory reject <nota>
```

O relatório de cada execução entra sozinho, na categoria `SESSION`.

## 3. Ligar um vault do Obsidian

Sem vault, as notas ficam no banco cifrado do DocGen. Com um, as novas viram arquivos Markdown que você lê e
edita no Obsidian. **Experimente antes com um vault de teste.**

**Windows (PowerShell):**

```powershell
docgen memory connect "$HOME\Documents\vault-de-teste"
```

**Linux e macOS:**

```bash
docgen memory connect ~/Documents/vault-de-teste
```

- **Onde o DocGen escreve:** só na pasta `DocGen/` do vault. O resto ele nem lê.
- **Ler outras pastas:** `--include-folder=<pasta>` deixa o DocGen ler e pesquisar uma pasta sua, sem nunca
  mudar nada nela.
- **Texto puro:** as notas no vault não são cifradas. As que já estavam no banco só vão para lá com
  `--export-notes`.
- **Mudou no Obsidian:** o DocGen lê de novo antes de cada busca. `docgen memory sync` lê na hora.
- **Desligar:** `docgen memory disconnect`. Os arquivos ficam no vault.

Se a pasta do vault sair do lugar, por exemplo num disco desconectado, a busca responde com a última
leitura, e gravar uma nota falha com `VAULT_UNAVAILABLE`. Devolva a pasta ao lugar ou desligue o vault.

Mais detalhes na [referência da CLI, seção 10](../cli/README.md#10-memória-docgen-memory).
