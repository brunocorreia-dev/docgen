# docgen-desktop

Interface JavaFX e ponto de entrada da aplicação DocGen. Inicia e encerra o contexto Spring do
`docgen-backend` na mesma JVM (ADR 0002).

**Status:** Fase 02 em andamento. Existem o launcher, a integração do ciclo de vida com o
Spring, a janela principal com navegação esqueleto (todas as áreas ainda são marcadores de
lugar), i18n pt-BR/en e o utilitário de tarefas de fundo. A interface completa vem na Fase 06
(EP-09).

## Como executar (desenvolvimento)

Requer JDK 21. Na raiz do repositório:

```bash
./mvnw install
```

```bash
./mvnw -pl docgen-desktop javafx:run
```

Propriedades de sistema úteis (passe com `-D` à JVM):

| Propriedade | Efeito |
|---|---|
| `docgen.data-dir` | Usa outra pasta de dados (testes e desenvolvimento). |
| `docgen.locale` | Idioma da interface: `pt-BR` (padrão) ou `en`. |
| `docgen.smoke-test` | `true`: imprime `DOCGEN_SMOKE_OK` quando a janela aparece e encerra. Usado nas verificações de empacotamento. |

Códigos de saída: `0` execução normal, `1` falha na inicialização, `2` outra instância já usa a
pasta de dados.

## Organização

| Pacote | Conteúdo |
|---|---|
| `app` | `DocGenLauncher` (`main`), `DocGenFxApplication` (ciclo de vida), `DesktopConfiguration` (Spring). |
| `shell` | Janela principal, `ShellViewModel`, seções de navegação. |
| `i18n` | `Messages`, acesso ao `ResourceBundle` `i18n/messages`. |
| `ui` | `UiTaskRunner`: trabalho em thread de fundo, resultado na thread JavaFX. |

Os testes não iniciam o toolkit JavaFX: cobrem o ciclo de vida, o ViewModel, os textos e o
`UiTaskRunner`. A abertura real da janela é verificada pelo modo `docgen.smoke-test` sob Xvfb.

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
