# DocGen: comece por aqui

Este é o kit de uso pessoal do DocGen para Windows 10 e 11 de 64 bits: o instalador, um menu, um projeto
de exemplo e os guias. O DocGen roda no seu computador e não manda os seus arquivos para fora dele.

> **Build interno de desenvolvimento.** DocGen @VERSION@, commit `@COMMIT@`, gerado em @BUILT_AT@. Não é
> uma versão publicada, e o instalador não é assinado. Use em cópias dos seus projetos ou só para
> leitura, como explicam as [limitações](documentation/limitacoes-conhecidas.md).

## 1. Extraia e confira

Extraia o `.zip` inteiro numa pasta sua. De dentro do `.zip`, o menu não funciona.

Abra o PowerShell nessa pasta e compare o hash do instalador com o da lista:

```powershell
(Get-FileHash .\installer\@INSTALLER@ -Algorithm SHA256).Hash
Select-String -Path .\checksums\SHA256SUMS -Pattern '@INSTALLER@'
```

Se os dois forem diferentes, não instale: baixe o kit de novo.

## 2. Instale

Abra `installer\@INSTALLER@`. O Windows pode mostrar "O Windows protegeu o computador", porque o
instalador não é assinado: **Mais informações → Executar assim mesmo**
([e se essa opção não aparecer](documentation/instalacao.md#o-windows-11-bloqueia-e-não-deixa-continuar)).
Ele instala só para o seu usuário e não pede administrador. Java e Python já vêm dentro.

Já tem um build de teste do DocGen? Desinstale-o antes ([como](#desinstalar)): o Windows não troca um
build por outro com o mesmo número de versão. Os seus dados ficam.

## 3. Abra o menu

Dê dois cliques em `DocGen.cmd`. O Windows pode pedir uma confirmação, porque o arquivo veio da Internet.
Na primeira vez, siga esta ordem:

| Opção | O que faz |
|---|---|
| 1 | Verifica a instalação |
| 7 | Mostra o DocGen num projeto de exemplo, sem usar nada seu |
| 2 | Prepara o DocGen: a sua pasta de dados e a chave dela |
| T | Abre um terminal com o comando `docgen`, para registrar o seu primeiro projeto |

Nada disso precisa de IA. Para usar os agentes, instale o [Ollama](https://ollama.com) e um modelo; a
opção 3 diz o que falta.

## 4. Siga os guias

| Guia | Para quê |
|---|---|
| [Primeiros passos](documentation/primeiros-passos.md) | Da instalação ao primeiro projeto |
| [Fluxo de trabalho](documentation/fluxo-de-trabalho.md) | O dia a dia: consultar, planejar, aprovar, revisar |
| [Solução de problemas](documentation/solucao-de-problemas.md) | O que fazer quando algo falha |
| [Backup e recuperação](documentation/backup-e-recuperacao.md) | Guardar e trazer de volta os seus dados |
| [Notas da versão](documentation/@VERSION@.pt-BR.md) ([em inglês](documentation/@VERSION@.md)) | O que esta versão faz, os limites e como dar retorno |

## O comando `docgen` em qualquer terminal

É opcional e muda só o `PATH` do seu usuário:

```powershell
powershell -ExecutionPolicy Bypass -File .\windows\Set-DocGenPath.ps1
```

Para desfazer, rode de novo com `-Remove`. Faça isso antes de desinstalar.

## Desinstalar

**Configurações → Aplicativos → Aplicativos instalados → DocGen → Desinstalar.** Os seus dados ficam em
`%LOCALAPPDATA%\DocGen` e não são apagados.
