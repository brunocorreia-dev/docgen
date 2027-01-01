# Instalação, primeiros passos e desinstalação

> Situação: **a primeira versão (0.1.0) está em preparação.** Quando sair, os instaladores ficarão na
> página [Releases](https://github.com/brunocorreia-dev/docgen/releases) do repositório. Até lá, use os
> builds de teste do CI: [Primeiros passos](primeiros-passos.md#1-baixe) diz onde baixar. As novidades e
> as limitações estão no [`CHANGELOG.md`](../../CHANGELOG.md). Os instaladores **não são assinados**
> (decisão D-22 em aberto); a seção 2 explica como conferir o download e abrir o aplicativo assim mesmo.

## 1. O que é instalado

| Sistema | Arquivo | Para quem |
|---|---|---|
| Linux | `.deb` (`docgen_…_amd64.deb`) | Ubuntu 24.04, Debian 13 ou mais novos, e derivados; 64 bits (x86-64) |
| Windows | `.msi` (`DocGen-….msi`) | Windows 10 e 11, 64 bits; instalação só para o usuário atual, sem administrador |
| macOS | `.dmg` (`DocGen-….dmg`) | macOS em Apple Silicon (arm64) |

O instalador já traz o Java, o JavaFX e a engine Python do DocGen: **não é preciso instalar Java nem
Python.** O que fica de fora, de propósito, é o **Ollama**, que roda os modelos de IA neste
computador (D-17). Sem ele, o DocGen abre e gerencia projetos e documentos, mas não gera nada com IA.

As licenças do DocGen e de todo software de terceiros que vem no instalador ficam na pasta `legal`
do aplicativo (`THIRD-PARTY-NOTICES.md` lista cada componente):

| Sistema | Pasta |
|---|---|
| Linux | `/opt/docgen/lib/app/legal` |
| Windows | `%LOCALAPPDATA%\DocGen-App\app\legal` (ou a pasta escolhida na instalação) |
| macOS | `/Applications/DocGen.app/Contents/app/legal` (clique com o botão direito no app → **Mostrar Conteúdo do Pacote**) |

## 2. Conferir o download (instaladores não assinados)

Cada release e cada build do CI traz um arquivo `SHA256SUMS` com o hash do instalador (no kit do
Windows, em `checksums`). Confira antes de instalar, na pasta onde baixou os arquivos:

```bash
sha256sum --check SHA256SUMS --ignore-missing
```

No macOS:

```bash
shasum -a 256 --check SHA256SUMS --ignore-missing
```

No Windows (PowerShell), compare o resultado com a linha do `.msi` em `SHA256SUMS`:

```powershell
Get-FileHash .\DocGen-*.msi -Algorithm SHA256
```

Se o hash não bater, **não instale**: baixe de novo pela página de releases do repositório.

O `SHA256SUMS` está na mesma página dos instaladores: quem conseguisse trocar um instalador ali
poderia trocar a lista junto. Numa release, com o [GitHub CLI](https://cli.github.com/) instalado,
confira também que o instalador foi gerado pelo workflow de release deste repositório:

```bash
gh attestation verify <instalador baixado> --repo brunocorreia-dev/docgen
```

## 3. Instalar

### Linux (`.deb`)

```bash
sudo apt install ./docgen_*_amd64.deb
```

O aplicativo fica em `/opt/docgen` e aparece no menu de aplicativos, no grupo de desenvolvimento. Para abrir pelo
terminal: `/opt/docgen/bin/DocGen`.

O pacote depende da `libsecret-1-0`, que o `apt` instala junto se faltar. Com ela, o DocGen guarda
no chaveiro da sessão a chave que protege o banco de dados (seção 6). Sem sessão gráfica (SSH, WSL),
não há chaveiro, e o DocGen avisa em **Configurações** que a chave ficou só num arquivo.

Em sistemas sem ambiente gráfico completo (contêineres, servidores), o registro do atalho no menu
pode falhar com "No writable system menu directory found". Criar as pastas
`/etc/xdg/menus` e `/usr/share/desktop-directories` antes de instalar resolve
(pendência 7 do [spike de empacotamento](../desenvolvimento/spike-empacotamento-desktop.md)).

### Windows (`.msi`)

1. Abra o `.msi`. Como o instalador não é assinado, o SmartScreen pode mostrar "O Windows protegeu
   o computador": clique em **Mais informações** e depois em **Executar assim mesmo**, somente se o
   hash conferiu na seção 2. Se não houver **Executar assim mesmo**, veja
   [abaixo](#o-windows-11-bloqueia-e-não-deixa-continuar).
2. Escolha a pasta de instalação ou aceite a sugerida, `%LOCALAPPDATA%\DocGen-App`. A
   instalação é só para o seu usuário e não pede administrador. Não instale dentro da pasta de dados
   (`%LOCALAPPDATA%\DocGen`, seção 6).
3. O DocGen aparece no menu Iniciar e na área de trabalho.
4. A linha de comando fica na pasta `bin`, dentro da pasta de instalação. O instalador não muda o seu
   `PATH`. Para usar `docgen` em qualquer terminal, rode o script do kit, que muda só o `PATH` do seu
   usuário:

   ```powershell
   powershell -ExecutionPolicy Bypass -File .\windows\Set-DocGenPath.ps1
   ```

   `-Remove` desfaz, e `-WhatIf` mostra o que ele faria. Sem o kit, veja a
   [seção 7 do guia da CLI](../cli/README.md#7-instalação-o-comando-docgen-no-path).

**Sem instalar.** O artefato `docgen-Windows-portable` do CI é a pasta que o instalador criaria, com Java e
Python dentro. Extraia numa pasta sua e abra `DocGen.exe`, ou use `bin\docgen.exe` num terminal. Os scripts do
kit aceitam essa pasta em `-InstallDir`. Ela não aparece no menu Iniciar: para remover, apague a pasta. Os dados
ficam no mesmo lugar dos da versão instalada (seção 6).

#### O Windows 11 bloqueia e não deixa continuar

É o **Controle Inteligente de Aplicativos**, que pode estar ligado numa instalação nova do Windows 11. Ele barra
programas sem assinatura que a Microsoft não conhece, e ela
[não oferece como liberar um só](https://support.microsoft.com/pt-br/windows/security/threat-malware-protection/smart-app-control-frequently-asked-questions).
Para ver se está ligado: **Segurança do Windows → Controle de aplicativos e do navegador**. Com ele ligado, há
três caminhos:

- esperar um instalador assinado, o que depende de uma [decisão em aberto](../arquitetura/decisoes-pendentes.md#d-22);
- usar outro computador, ou o pacote do Linux dentro do WSL. Este deve funcionar, mas ainda não foi testado;
- desligar a proteção. Ela vale para o computador inteiro, e não só para o DocGen: pese isso antes.

### macOS (`.dmg`)

1. Abra o `.dmg` e arraste o **DocGen** para a pasta **Aplicativos**.
2. Na primeira abertura, o Gatekeeper bloqueia o aplicativo por não ser assinado. Abra
   **Ajustes do Sistema → Privacidade e Segurança**, role até a mensagem sobre o DocGen e clique em
   **Abrir mesmo assim**; confirme com sua senha. Faça isso somente se o hash conferiu na seção 2.
3. Depois de cada atualização, o macOS pergunta se o DocGen pode usar o item "DocGen database key"
   das Chaves (seção 6). Digite sua senha e escolha **Permitir sempre**. A pergunta volta a cada
   versão enquanto os instaladores não forem assinados (D-22). Se negar, o DocGen não abre os dados
   até você permitir.

Se o macOS disser que o DocGen **"está danificado e não pode ser aberto"**, sem a opção de abrir
mesmo assim, a assinatura do aplicativo não confere com o arquivo baixado. Isso é um defeito do
instalador: abra uma [issue](https://github.com/brunocorreia-dev/docgen/issues). Só se o hash
conferiu na seção 2, dá para abrir assim mesmo tirando a marca de download do aplicativo:

```bash
xattr -dr com.apple.quarantine /Applications/DocGen.app
```

Esse comando desliga a verificação do Gatekeeper para o DocGen; não use com aplicativos de origem
desconhecida.

## 4. Instalar o Ollama

Baixe o Ollama pelo site oficial (`ollama.com`) e abra-o. O DocGen procura o Ollama apenas no
endereço local (`127.0.0.1:11434`); um endereço remoto é recusado para que nenhum conteúdo dos seus
projetos saia do computador (D-23).

O DocGen não instala o Ollama nem baixa modelos por conta própria. [IA com o Ollama](configuracao-ollama.md)
explica como escolher um modelo e o que funciona sem nenhum.

## 5. Primeiros passos no aplicativo

Para a linha de comando, veja [Primeiros passos](primeiros-passos.md).

1. **Modelos de IA:** confira se o Ollama aparece como disponível (use **Atualizar** depois de
   abri-lo). A tela mostra a memória e a placa de vídeo detectadas e uma estimativa de quais modelos
   cabem nesta máquina.
2. **Baixar um modelo:** informe o nome (por exemplo, `llama3.2:3b`) e confirme. A confirmação diz
   de qual registro o Ollama vai baixar e quanto espaço livre há. Tamanho e licença aparecem nos
   detalhes do modelo depois do download; confira a licença antes de usar. Defina o modelo padrão.
3. **Projetos → Novo projeto:** escolha a pasta de um repositório. O DocGen só lê os arquivos quando
   você pede uma análise, um documento ou uma resposta no chat, nunca executa o código do projeto e
   ignora o que está no `.gitignore`, pastas como `.git` e `node_modules` e arquivos de credenciais.
4. **Análise de código → Analisar projeto:** o relatório separa os fatos extraídos dos arquivos da
   interpretação do modelo e lista os arquivos enviados ao modelo local e os deixados de fora, com o
   motivo. A aba "Arquivos do projeto" mostra o repositório como o DocGen o enxerga.
5. **Documentos → Gerar nova versão:** gera um rascunho de `README.md` ou `ARCHITECTURE.md`. Revise,
   edite e compare versões. Para gravar no repositório, permita a escrita na área Projetos e use
   **Aplicar no repositório…**: o DocGen mostra a diferença e só escreve depois da sua confirmação.
   O arquivo anterior fica guardado como versão do documento; para voltar a ele, selecione essa
   versão e aplique de novo. Ao exportar para uma pasta, o DocGen não guarda cópia do arquivo que
   substitui.

## 6. Onde ficam os dados

Projetos, versões de documentos, conversas, configurações, logs e cópias de segurança do banco ficam numa
pasta só do seu usuário (permissões restritas ao dono onde o sistema permite):

| Sistema | Pasta de dados |
|---|---|
| Linux | `$XDG_DATA_HOME/docgen`, normalmente `~/.local/share/docgen` |
| Windows | `%LOCALAPPDATA%\DocGen` |
| macOS | `~/Library/Application Support/DocGen` |

Os logs ficam em `logs/` dentro dessa pasta. Eles não guardam conteúdo dos arquivos nem das
conversas, e valores com cara de token ou senha são mascarados.

O banco de dados é cifrado. A chave fica em `keys/database.key`, protegida pelo cofre do sistema
(ADR 0009):

| Sistema | Cofre |
|---|---|
| Linux | Chaveiro da sessão (Secret Service, como o GNOME Keyring) |
| Windows | Sua conta do Windows (DPAPI) |
| macOS | Chaves (Keychain) de login, item "DocGen database key" |

**Configurações** mostra qual está em uso. Sem chaveiro disponível (Linux sem sessão gráfica), a
chave fica num arquivo que só o seu usuário lê, e a tela mostra um aviso. Quando o chaveiro puder
ser usado, a chave passa para ele na abertura seguinte.

Por isso, **a pasta de dados não abre em outra conta nem em outro computador**, e perder o item do
cofre (reinstalar o sistema, apagar o chaveiro) torna os dados ilegíveis. O DocGen avisa e não
apaga nada. Os documentos aplicados no repositório continuam lá como arquivos normais.

## 7. Atualizar

Os dados ficam fora da pasta de instalação e continuam lá. Antes, feche o aplicativo e o servidor local e
faça uma [cópia de segurança](backup-e-recuperacao.md). Não volte depois a um DocGen mais antigo: ele não
conhece o banco de um mais novo.

| Sistema | Versão mais nova | Outro build com o mesmo número de versão |
|---|---|---|
| Windows | Abra o `.msi` novo, que troca o anterior | Desinstale o anterior e instale o novo. Sem isso, o Windows recusa: "Outra versão deste produto já está instalada" |
| Linux | `sudo apt install ./docgen_*_amd64.deb` | `sudo apt install --reinstall ./docgen_*_amd64.deb`. Sem `--reinstall`, o `apt` não faz nada e diz que já é a versão mais nova |
| macOS | Arraste o app novo e escolha **Substituir** | Igual |

Os builds de teste têm todos o número 0.1.0. `docgen doctor` mostra de que commit é o build instalado.

## 8. Desinstalar

| Sistema | Como |
|---|---|
| Linux | `sudo apt remove docgen`. Se criou o comando `docgen`, apague-o com `sudo rm /usr/local/bin/docgen` |
| Windows | Configurações → Aplicativos → Aplicativos instalados → DocGen → Desinstalar. Se usou o `Set-DocGenPath.ps1`, rode-o antes com `-Remove` |
| macOS | Arraste `DocGen` de Aplicativos para o Lixo. Se criou o comando `docgen`, apague-o como no Linux |

A desinstalação **não apaga a pasta de dados** (seção 6), para que uma reinstalação encontre seus
projetos e documentos. Para remover tudo, apague essa pasta depois de desinstalar e, no macOS e no
Linux, o item "DocGen database key" no app Acesso às Chaves ou em Senhas e Chaves. Os modelos
baixados pertencem ao Ollama: remova-os na área Modelos de IA antes de desinstalar, ou pelo próprio
Ollama.
