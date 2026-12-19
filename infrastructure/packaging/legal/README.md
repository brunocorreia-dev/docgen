# Avisos de terceiros do instalador

O `package.sh` monta a pasta `legal/` do aplicativo com `third_party.py`. Ela vai em todo
instalador, ao lado dos jars: `/opt/docgen/lib/app/legal` no Linux,
`%LOCALAPPDATA%\DocGen-App\app\legal` no Windows e `DocGen.app/Contents/app/legal` no macOS.

| Arquivo | Conteúdo |
|---|---|
| `LICENSE`, `NOTICE` | Licença e aviso do próprio DocGen (raiz do repositório) |
| `THIRD-PARTY-NOTICES.md` | Uma linha por componente: versão, licença (SPDX), arquivos de licença e código-fonte |
| `licenses/<SPDX>.txt` | Texto de cada licença citada na tabela |
| `java/<jar>/` | Arquivos de licença e `NOTICE` que vêm dentro de cada jar, no mesmo caminho que têm no jar (`META-INF/LICENSE`, por exemplo) |
| `python/<distribuição>-<versão>/` | Arquivos de licença de cada distribuição Python da engine, no caminho que têm dentro do `.dist-info` |
| `openjfx/`, `cpython/` | Licenças e avisos do OpenJFX e do CPython |

O runtime Java (OpenJDK) traz os próprios avisos em `runtime/legal/`, um arquivo por módulo,
gerados pelo `jlink`.

## De onde vem a lista

- **Java:** um SBOM CycloneDX das dependências de runtime de cada módulo empacotado
  (`docgen-desktop` e `docgen-cli`), casado com os jars realmente copiados para `lib/` e `fx/`.
  Um jar que aparece nos dois SBOMs é o mesmo arquivo e vale a primeira entrada. Um jar fora de
  todos os SBOMs é erro.
- **Python:** os índices (`*.toc`) do PyInstaller, que listam cada arquivo embutido na engine.
  Cada arquivo de `site-packages` é atribuído à distribuição que o instalou (pelos `RECORD`). Um
  arquivo sem dono é erro. Bibliotecas do sistema conhecidas (`libgcc_s`, runtime do Visual C++)
  entram numa seção própria; qualquer outra é erro.
- **Código-fonte:** o link do POM (SCM ou site) ou o `Project-URL` de rótulo `Source`,
  `Repository` ou equivalente. Num link do GitHub fica só a raiz do repositório, porque o Maven
  acrescenta o `artifactId` de cada módulo ao link herdado do POM pai, o que dá páginas que não
  existem. Um link de outro site que venha errado do POM é corrigido em `SOURCES`.

## Quando o build falha

O script prefere falhar a gerar um aviso incompleto. As mensagens dizem o que fazer:

| Mensagem | O que fazer |
|---|---|
| `unknown license` | Acrescentar o nome que o POM usa a `ALIASES`, com o identificador SPDX |
| `no SPDX license expression` | Acrescentar a distribuição a `PYTHON_LICENSES` |
| `no license text … for: X` | Baixar `X.txt` de [spdx/license-list-data](https://github.com/spdx/license-list-data/tree/main/text) para `texts/spdx/` |
| `needs the component's copyright notice` | Licença MIT/BSD sem arquivo no jar: copiar o arquivo de licença da tag do componente para `texts/java/<groupId>/` |
| `ships no license file` | Distribuição Python sem arquivo de licença: verificar a versão; não contornar |
| `two license files would be written to` | Um arquivo de `texts/java/<groupId>/` tem o mesmo nome de um arquivo do jar: o jar já traz a licença, remover a cópia de `texts/` |

Os textos em `texts/` são cópias fiéis das fontes: não reformate (ver `.editorconfig`).

As regras do script (licenças, links de código-fonte, arquivos de licença, índices do
PyInstaller) têm testes em `tests/`, que o workflow `scripts.yml` roda a cada mudança:

```bash
python3 -m unittest discover -s infrastructure/packaging/legal/tests
```

## Código-fonte de componentes GPL

OpenJDK e OpenJFX são GPL-2.0 com Classpath Exception; o bootloader do PyInstaller é GPL-2.0 com
exceção para o executável gerado. A tabela aponta o repositório de cada um, na versão embutida.
