# Primeiros passos

Do download ao primeiro projeto. Nada aqui usa IA, e o DocGen não muda nenhum arquivo do seu projeto.

Os comandos `docgen` são iguais no PowerShell e nos terminais de Linux e macOS. O que muda de um sistema
para outro aparece em blocos separados.

## 1. Baixe

Ainda não há versão publicada. Os pacotes de teste são gerados pelo CI e ficam disponíveis por 7 dias:

1. Entre no GitHub e abra a lista das
   [execuções da `main` que deram certo](https://github.com/brunocorreia-dev/docgen/actions/workflows/java.yml?query=branch%3Amain+is%3Asuccess).
2. Escolha a mais recente. As de outras branches podem ter um DocGen incompleto.
3. Em **Artifacts**, baixe o do seu sistema:

| Sistema | Artefato | O que vem |
|---|---|---|
| Windows | `docgen-Windows-kit` | O instalador, um menu, um projeto de exemplo e estes guias |
| Linux | `docgen-Linux-deb` | O instalador e o `SHA256SUMS` |
| macOS | `docgen-macOS-dmg` | O instalador e o `SHA256SUMS` |

Extraia o `.zip` inteiro e abra um terminal na pasta extraída.

## 2. Confira o arquivo

O hash do instalador tem de ser igual ao da lista. Se não for, baixe de novo.

**Windows (PowerShell):**

```powershell
(Get-FileHash .\installer\DocGen-*.msi -Algorithm SHA256).Hash
Select-String -Path .\checksums\SHA256SUMS -Pattern 'installer'
```

**Linux:**

```bash
sha256sum --check SHA256SUMS
```

**macOS:**

```bash
shasum -a 256 --check SHA256SUMS
```

## 3. Instale

Já tem um build de teste instalado? Veja antes [como atualizar](instalacao.md#7-atualizar).

- **Windows:** abra o `.msi` da pasta `installer`.
- **Linux:** `sudo apt install ./docgen_*_amd64.deb`
- **macOS:** abra o `.dmg` e arraste o DocGen para Aplicativos.

Os instaladores não são assinados, e o Windows e o macOS avisam. O [guia de instalação](instalacao.md#3-instalar)
diz o que fazer em cada um.

## 4. Deixe o comando `docgen` ao alcance

**Windows**, para esta janela do PowerShell:

```powershell
$env:Path = "$env:LOCALAPPDATA\DocGen-App\bin;$env:Path"
```

Para valer em todas as janelas, use o script do kit. Ele muda só o `PATH` do seu usuário, e `-Remove` desfaz:

```powershell
powershell -ExecutionPolicy Bypass -File .\windows\Set-DocGenPath.ps1
```

**Linux:**

```bash
sudo ln -sf /opt/docgen/bin/docgen-cli /usr/local/bin/docgen
```

**macOS:**

```bash
sudo mkdir -p /usr/local/bin
sudo ln -sf /Applications/DocGen.app/Contents/MacOS/docgen-cli /usr/local/bin/docgen
```

## 5. Confira a versão

```bash
docgen --version
```

Se abrir o aplicativo em vez de mostrar a versão, a pasta errada está no `PATH`
([o que fazer](solucao-de-problemas.md#o-comando-docgen-não-funciona)).

## 6. Prepare o DocGen

```bash
docgen init --guided
```

Ele cria a sua pasta de dados, com um banco cifrado, e examina a máquina. Se faltar, pergunta o modelo
padrão e a pasta do primeiro projeto. `Enter` deixa a pergunta para depois.

## 7. Veja se está tudo certo

```bash
docgen status
docgen doctor
```

`status` mostra o estado de cada parte. `doctor` examina mais coisas e diz o que fazer. Sem o Ollama, o
primeiro diz `DEGRADED` e o segundo, `WARNING`: o DocGen funciona, só a parte de IA não.

## 8. Registre um projeto

Comece com uma cópia ou com um projeto que esteja no Git. Há um de exemplo no kit, em
`examples\sample-project`, e [no repositório](../../infrastructure/packaging/kit/sample-project).

```bash
docgen project add "caminho/do/projeto"
```

O DocGen só lê. Para escrever, ele precisa de uma permissão sua por projeto, que começa desligada.

## 9. Conheça o projeto

Dentro da pasta do projeto, não é preciso dizer o nome dele. De outra pasta, ponha o nome no fim.

```bash
docgen project summary
docgen project inspect
docgen architecture
docgen project search "o que procurar"
```

| Comando | Responde |
|---|---|
| `project summary` | O que é este projeto? Linguagens, módulos, documentação, últimas tarefas |
| `project inspect` | O que o DocGen pode ler, o que fica de fora e por quê |
| `architecture` | Que módulos existem e quem depende de quem |
| `project search` | Onde está o código que trata deste assunto |

A busca é por palavras e não traduz: num código em inglês, procure em inglês.

## 10. Guarde e ache uma memória

Uma decisão, uma convenção ou um problema conhecido que o DocGen deve lembrar:

```bash
docgen memory add --category=DECISION --title="Datas em UTC" --body="O banco guarda datas em UTC."
docgen memory search "datas"
```

`DECISION` é de um projeto: rode dentro da pasta dele ou use `--project=<nome>`. As outras categorias estão
em [Memória e Obsidian](memoria-e-obsidian.md).

## 11. Ligue e desligue o servidor local

É opcional. Sem ele, cada comando abre o banco: nas máquinas de teste, de 5 a 20 segundos, e o Windows foi
o mais lento. Com ele, de 1 a 2.

```bash
docgen serve
```

O terminal fica ocupado. Em outro, use os comandos normalmente e, no fim:

```bash
docgen serve --stop
```

## E agora

| Para | Veja |
|---|---|
| Usar os agentes de IA | [IA com o Ollama](configuracao-ollama.md) |
| O dia a dia com planos e alterações | [Fluxo de trabalho](fluxo-de-trabalho.md) |
| Saber o que o DocGen pode fazer | [Permissões e segurança](permissoes-e-seguranca.md) |
| Resolver um erro | [Solução de problemas](solucao-de-problemas.md) |
