# Rodar o DocGen hoje

Dois caminhos. O primeiro é o mais simples; o segundo serve para quem quer a versão mais nova do
código.

## Caminho A — instalador gerado pelo CI (recomendado)

1. No GitHub, abra **Actions → java**, escolha a execução mais recente da `main` com sucesso e
   baixe o artefato do seu sistema (`docgen-Windows-msi`, `docgen-macOS-dmg` ou `docgen-Linux-deb`).
2. Confira o hash com o `SHA256SUMS` que vem no artefato
   (ver [instalação, seção 2](instalacao.md#2-conferir-o-download-instaladores-não-assinados)).
3. Instale seguindo a [seção 3 da instalação](instalacao.md#3-instalar).
4. Instale e inicie o [Ollama](instalacao.md#4-instalar-o-ollama).
5. Abra o DocGen, vá em **Modelos de IA** e baixe um modelo pela própria tela.

## Caminho B — a partir do código

Pré-requisitos: JDK 21 (por exemplo, Temurin), [uv](https://docs.astral.sh/uv/) e Git. O Python é
instalado pelo próprio `uv`.

```bash
git clone https://github.com/brunocorreia-dev/docgen.git
cd docgen/docgen-ai
uv sync --locked          # ambiente da engine Python
cd ..
./mvnw -B -ntp install -DskipTests   # no Windows: .\mvnw.cmd
# Linux/macOS: aponta a engine para o ambiente do uv
JAVA_TOOL_OPTIONS="-Ddocgen.engine.command=$PWD/docgen-ai/.venv/bin/python,-m,docgen_ai" \
  ./mvnw -pl docgen-desktop javafx:run
```

No Windows (PowerShell):

```powershell
$env:JAVA_TOOL_OPTIONS = "-Ddocgen.engine.command=$PWD\docgen-ai\.venv\Scripts\python.exe,-m,docgen_ai"
.\mvnw.cmd -pl docgen-desktop javafx:run
```

Mais detalhes em [docgen-desktop/README.md](../../docgen-desktop/README.md).

## Primeira execução: o que acontece com os seus dados

- A pasta de dados é criada (`%LOCALAPPDATA%\DocGen` no Windows; veja a
  [seção 6 da instalação](instalacao.md) para os outros sistemas).
- Uma chave aleatória é gerada e guardada em `keys/database.key`. No Windows, ela fica selada pelo
  sistema para a sua conta (DPAPI). **Todo o banco de dados é cifrado com essa chave:** conversas,
  rascunhos, relatórios e requisitos.
- Se você vem de uma versão anterior, o banco é convertido para o formato cifrado automaticamente,
  e as cópias antigas sem cifra são apagadas.
- **Importante:** a chave fica presa à sua conta do sistema. Se a pasta de dados for copiada para
  outra conta ou outro computador, ou se o perfil do Windows for recriado, o DocGen não abre esses
  dados e avisa, sem apagar nada. Os documentos que você aplicou no repositório continuam no
  repositório, como arquivos normais.

## Primeiro uso sugerido

1. **Projetos → Novo projeto**: aponte para um repositório local.
2. **Análise**: gere o relatório e veja a lista de arquivos enviados ao modelo e dos excluídos.
3. **Requisitos**: cadastre os requisitos, peça a revisão por IA e gere o `REQUIREMENTS.md`.
4. **Documentos**: gere o README, revise a diferença e aplique no repositório só se quiser.
