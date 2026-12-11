# docgen-desktop

Interface JavaFX e ponto de entrada da aplicação DocGen. Inicia e encerra o contexto Spring do
`docgen-backend` na mesma JVM (ADR 0002).

**Status:** Fase 06 implementada no PR #21 (aguarda revisão). Todas as áreas da janela têm
conteúdo: painel, projetos, análise de código (com relatório de contexto e estrutura de
arquivos), documentos (visualização segura de Markdown, editor, versões, diferenças, aplicação
confirmada, exportação, importação), chat com streaming, modelos de IA (Ollama, hardware,
download, remoção, teste de inferência, fila com cancelamento, teste da engine), histórico e
configurações.

## Como executar (desenvolvimento)

Requer JDK 21. Na raiz do repositório:

```bash
./mvnw install
```

```bash
./mvnw -pl docgen-desktop javafx:run
```

Para usar a engine em desenvolvimento, crie o ambiente dela (`uv sync` em `docgen-ai/`) e passe
o comando à JVM do app:

```bash
JAVA_TOOL_OPTIONS="-Ddocgen.engine.command=$PWD/docgen-ai/.venv/bin/python,-m,docgen_ai" ./mvnw -pl docgen-desktop javafx:run
```

Propriedades de sistema úteis (passe com `-D` à JVM):

| Propriedade | Efeito |
|---|---|
| `docgen.data-dir` | Usa outra pasta de dados (testes e desenvolvimento). |
| `docgen.locale` | Idioma da interface: `pt-BR` ou `en`. Sem ela, vale a configuração `ui.language` (tela Configurações), aplicada no próximo início. |
| `docgen.smoke-test` | `true`: monta todas as áreas da janela, imprime `DOCGEN_SMOKE_OK` e encerra (código `1` se alguma área falhar). Usado nas verificações de empacotamento. |
| `docgen.smoke-test.engine` | Com `docgen.smoke-test`: antes de encerrar, espera a engine e envia um eco por ela (`DOCGEN_SMOKE_ENGINE_OK pid=…`). |
| `docgen.engine.command` / `docgen.engine.directory` | Onde está a engine; ver o [README do backend](../docgen-backend/README.md#engine-adr-0004-contrato-engine-api-11). |

Códigos de saída: `0` execução normal, `1` falha na inicialização, `2` outra instância já usa a
pasta de dados, `3` a engine não respondeu no modo `docgen.smoke-test.engine`.

## Organização

| Pacote | Conteúdo |
|---|---|
| `app` | `DocGenLauncher` (`main`), `DocGenFxApplication` (ciclo de vida), `DesktopConfiguration` (Spring). |
| `shell` | Janela principal, `ShellViewModel`, seções de navegação. |
| `i18n` | `Messages`, acesso ao `ResourceBundle` `i18n/messages`. |
| `app` → `DesktopAreas` | Liga cada ViewModel aos serviços do backend (único ponto que conhece os beans Spring). |
| `ui` | `UiTaskRunner` (fundo → thread JavaFX), `AsyncViewModel` (base das áreas: ocupado, mensagem), `ErrorMessages` (falha → frase localizada, sem expor a mensagem técnica), `Dialogs` (confirmações), `Formats`, `Views`. |
| `markdown` | Parser e visualização de Markdown com nós nativos (D-13, opção a): HTML vira texto, imagem vira marcador com o endereço, link mostra o endereço e não abre nada. |
| `dashboard`, `projects`, `analysis`, `documents`, `chat`, `ai`, `history`, `settings` | Uma área cada: `*ViewModel` (estado observável, interface `Backend` própria) e `*View` (nós construídos em código). |

Cada ViewModel declara uma interface `Backend` pequena com o que usa; os testes passam
implementações falsas e um executor de UI direto, sem iniciar o toolkit JavaFX. Também há testes
dos textos (toda chave e todo valor de enum exibido existe em pt-BR e en), do parser de Markdown e
uma varredura das fontes que proíbe `WebView`, `ImageView`, `new Image(`, `Hyperlink`,
`HostServices` e `java.awt.Desktop`. A montagem real das telas é verificada pelo
`infrastructure/packaging/desktop/smoke-test.sh` sob Xvfb.

## Responsabilidades

- Ciclo de vida da aplicação (launcher, integração com o Spring).
- Telas: painel, projetos, análise, documentos, chat, IA, histórico, configurações.
- ViewModels com estado observável, sem regra de negócio (MVVM leve).
- Internacionalização (pt-BR padrão, en — D-18).

## Regras

- Nenhum I/O na thread JavaFX: as Views só chamam ViewModels, que usam o `UiTaskRunner`; os
  serviços recusam a thread da interface (`NoBlockingCallOnUiThreadTest` no backend).
- Toda escrita fora da pasta de dados (aplicar no repositório, exportar), remoção ou download de
  modelo passa por um diálogo de confirmação; aplicar no repositório mostra antes a diferença.
- Conteúdo gerado por IA é exibido sem carregar recursos remotos (D-13).
- Pacote base: `io.github.brunocorreiadev.docgen.desktop` (D-12).

Referências: [arquitetura geral](../docs/arquitetura/arquitetura-geral.md), [padrões](../docs/desenvolvimento/padroes.md).
