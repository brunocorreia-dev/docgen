# docgen-desktop

Interface JavaFX e ponto de entrada da aplicação DocGen. Inicia e encerra o contexto Spring do
`docgen-backend` na mesma JVM (ADR 0002).

**Status:** Existem o launcher, a integração do ciclo de vida com o Spring, a janela principal
com navegação esqueleto, i18n pt-BR/en e o utilitário de tarefas de fundo. A área "Modelos de
IA" tem só o teste de comunicação com a engine (esqueleto ponta a ponta da Fase 04, EP03-T10),
que usa o provedor de teste da engine, sem modelo de IA. As demais áreas ainda são marcadores de
lugar; a interface completa vem na Fase 06 (EP-09).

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
| `docgen.locale` | Idioma da interface: `pt-BR` (padrão) ou `en`. |
| `docgen.smoke-test` | `true`: imprime `DOCGEN_SMOKE_OK` quando a janela aparece e encerra. Usado nas verificações de empacotamento. |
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
| `ui` | `UiTaskRunner`: trabalho em thread de fundo, resultado na thread JavaFX. |
| `ai` | `EngineCheckViewModel` e `EngineCheckView`: status da engine e teste de comunicação. |

Os testes não iniciam o toolkit JavaFX: cobrem o ciclo de vida, os ViewModels, os textos e o
`UiTaskRunner`. A abertura real da janela, com a engine embutida respondendo, é verificada pelo
`infrastructure/packaging/desktop/smoke-test.sh` sob Xvfb.

## Responsabilidades

- Ciclo de vida da aplicação (launcher, integração com o Spring).
- Telas: painel, projetos, análise, documentos, chat, IA, histórico, configurações.
- ViewModels com estado observável, sem regra de negócio (MVVM leve).
- Internacionalização (pt-BR padrão, en — D-18).

## Regras

- Nenhum I/O na thread JavaFX.
- Conteúdo gerado por IA é exibido sem carregar recursos remotos (D-13).
- Pacote base: `io.github.brunocorreiadev.docgen.desktop` (D-12).

Referências: [arquitetura geral](../docs/arquitetura/arquitetura-geral.md), [padrões](../docs/desenvolvimento/padroes.md).
