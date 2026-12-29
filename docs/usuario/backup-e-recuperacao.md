# Backup e recuperação

Como guardar o que o DocGen sabe e como voltar depois de um problema. Os seus projetos não entram nestas
cópias: quem cuida deles é o Git.

## 1. Fazer uma cópia

Feche o aplicativo e o servidor local antes.

```bash
docgen serve --stop
docgen backup create
```

A cópia fica em `backups/`, na [pasta de dados](instalacao.md#6-onde-ficam-os-dados). O DocGen a abre e a lê
inteira antes de dizer que está pronta. Para guardar em outro disco, use `--to`:

```powershell
docgen backup create --to="D:\copias"
```

Faça uma antes de atualizar o DocGen e de vez em quando. O DocGen também copia o banco sozinho antes de
convertê-lo para uma versão nova.

> **A cópia só abre na mesma conta do mesmo computador.** Ela continua cifrada, e a chave não vai junto. Não
> serve para mudar de máquina nem para recuperar os dados depois de formatar.

## 2. Ver e conferir as cópias

```bash
docgen backup list
docgen backup verify
```

Sem um nome, `verify` confere a mais nova.

## 3. Trazer uma cópia de volta

O DocGen nunca escreve por cima dos dados em uso: ele cria uma pasta nova ao lado.

**Windows (PowerShell):**

```powershell
docgen backup restore <cópia> --into="$env:LOCALAPPDATA\DocGen-restaurado"
docgen --data-dir="$env:LOCALAPPDATA\DocGen-restaurado" project list
```

**Linux e macOS:**

```bash
docgen backup restore <cópia> --into="$HOME/docgen-restaurado"
docgen --data-dir="$HOME/docgen-restaurado" project list
```

Se o que voltou é o que você quer, feche tudo o que é do DocGen, mude o nome da pasta de dados atual e dê o
nome dela à nova. Guarde a antiga até ter certeza.

## 4. Continuar uma tarefa interrompida

O computador desligou, a janela fechou ou o Ollama parou no meio? A tarefa ficou guardada.

```bash
docgen workspace
docgen task show <tarefa>
docgen task resume <tarefa>
```

- **Parou no meio de uma escrita:** o DocGen desfaz a alteração pela metade. Se não conseguir, a tarefa diz
  `ROLLBACK_INCOMPLETE` e lista os arquivos; `task resume` termina a escrita.
- **Você mudou os mesmos arquivos depois:** `RESUME_CONFLICT`. Restaure-os, ou rode
  `docgen task resume <tarefa> --replan` para planejar sobre eles como estão.
- **Falhou por falta de algo**, como o Ollama desligado: resolva a causa e retome.

## 5. O banco não abre

**Não apague a pasta de dados.** O DocGen também não a apaga.

1. Rode `docgen doctor`. Ele diz se o problema é outro processo usando a pasta, a chave ou o banco.
2. Rode `docgen backup verify`:
   - **A cópia abre:** o banco em uso estragou. Restaure a cópia, como na seção 3.
   - **A cópia também não abre:** a chave não é desta conta ou deste computador. Entre na conta em que o
     DocGen foi usado. Se o Windows, o macOS ou o chaveiro foi refeito, os dados não têm como ser lidos.
3. Para trabalhar enquanto isso, use outra pasta:

   ```bash
   docgen --data-dir="<outra pasta>" init
   ```

O que você aplicou nos repositórios continua lá, como arquivos normais.
