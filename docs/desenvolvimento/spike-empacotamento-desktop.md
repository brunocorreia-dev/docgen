# Spike — Empacotamento do aplicativo desktop (EP01-T08)

| Campo | Valor |
|---|---|
| Data | 2026-12-10 |
| Autor | Bruno Correia |
| Decisões relacionadas | D-04, D-10, [ADR 0006](../adr/0006-versoes-da-fundacao-java.md) |
| Risco relacionado | R-01 |
| Scripts | [`infrastructure/packaging/desktop/`](../../infrastructure/packaging/desktop/) |
| CI | `.github/workflows/java.yml`, job `package` |

## Pergunta

É viável gerar, a partir do mesmo código, um instalador do DocGen para Linux, Windows e macOS
com Java e JavaFX embutidos (o usuário não instala nada), usando `jlink` e `jpackage` (D-10)?

## Como foi feito

1. `jdeps` calcula os módulos do JDK usados pelo aplicativo e suas dependências.
2. `jlink` gera um runtime com esses módulos, mais `javafx.controls`, `java.logging` e
   `jdk.localedata` (só `en` e `pt`). Os JARs de plataforma do OpenJFX entram no runtime como
   módulos; os JARs vazios do Maven são descartados.
3. `jpackage` gera a *app-image* (launcher + runtime + JARs do aplicativo no classpath) e o
   instalador nativo: `.deb`, `.msi` (por usuário) e `.dmg`.
4. Teste de fumaça: o aplicativo é iniciado com `-Ddocgen.smoke-test=true` e uma pasta de dados
   temporária. Ele abre a janela, registra `DOCGEN_SMOKE_OK` no log e encerra. O teste lê o log,
   e não a saída padrão, porque o launcher do Windows é um programa gráfico sem console.

## Resultados (CI, 2026-12-10)

"App-image abre": teste de fumaça na saída do `jpackage`. "Instalado abre": o CI instala o
pacote nativo e roda o teste de fumaça no launcher instalado (PR #7). Todos verdes na mesma
rodada.

| SO (runner) | Runtime | App-image | Instalador | App-image abre | Instalado abre |
|---|---|---|---|---|---|
| Linux (ubuntu-latest, x64) | 107 MB | 117 MB | `.deb`, 33 MB | Sim | Sim (`apt-get install`, `/opt/docgen`) |
| Windows (windows-latest, x64) | 97 MB | 106 MB | `.msi`, 40 MB | Sim | Sim (`msiexec /qn`, por usuário) |
| macOS (macos-26-arm64) | 106 MB | 107 MB | `.dmg`, 41 MB | Sim | Sim (`.app` copiado para `~/Applications`) |

Módulos do runtime (iguais nos três SOs): `java.base`, `java.compiler`, `java.desktop`,
`java.instrument`, `java.management`, `java.naming`, `java.prefs`, `java.scripting`,
`java.sql`, `jdk.jfr`, `jdk.unsupported`, `java.logging`, `jdk.localedata`, `javafx.controls`.

**Conclusão:** viável. O mesmo script gera e testa os três instaladores no CI. O risco R-01 cai
para a parte Java; a parte Python (D-09) continua aberta até o spike da Fase 04.

## Problemas encontrados e corrigidos

| Problema | Causa | Correção |
|---|---|---|
| Testes falhavam só no Windows ao apagar a pasta temporária | O Logback continua ativo depois do fechamento do contexto Spring e mantinha `docgen.log` aberto; o Windows não apaga arquivo aberto | Fechar a aplicação (e uma inicialização que falha) libera o arquivo de log; teste cobre (PR #5) |
| Empacotamento falhava só no macOS (`extra[@]: unbound variable`) | O macOS traz bash 3.2, que, com `set -u`, trata lista vazia como variável inexistente (corrigido no bash 4.4). Só no macOS a lista de opções extras ficava vazia | Expansão `${arr[@]+"${arr[@]}"}` nos dois scripts (PR #6) |
| No Windows, o teste não achava o app instalado | O `.msi` por usuário instala numa pasta diferente da suposta | O CI lê `INSTALLDIR` do log do instalador (PR #7) |
| `.deb` não terminava a instalação em sistemas sem ambiente gráfico (contêiner local e runner do CI) | O `postinst` gerado pelo `jpackage` registra o atalho no menu com `xdg-desktop-menu`, que falha com "No writable system menu directory found" quando faltam `/etc/xdg/menus` e `/usr/share/desktop-directories` | No CI, as pastas são criadas antes da instalação, como existem numa distribuição desktop (PR #7). No produto, ver pendência 7 |

Regra derivada: scripts que rodam no macOS devem funcionar no bash 3.2.

## Limitações e pendências (para decisão do autor)

1. **macOS sem assinatura nem notarização.** O Gatekeeper bloqueia aplicativos baixados que não
   foram assinados e notarizados. Isso exige conta Apple Developer (paga), o que conflita com o
   princípio "gratuito". Opções: documentar a liberação manual; aceitar o custo; distribuir só
   o código para macOS. Recomendação: decidir na Fase 08; até lá, documentar a liberação manual.
2. **Windows sem assinatura de código.** O SmartScreen exibe aviso para instaladores não
   assinados. Mesma natureza do item 1; mesma recomendação.
3. **macOS só Apple Silicon.** O runner é arm64. Macs Intel exigem o OpenJFX `mac` (x64) e um
   runner x64. Recomendação: adicionar o alvo Intel na Fase 08 se houver demanda.
4. **Versão do pacote no macOS.** O `jpackage` no macOS rejeita versão cujo primeiro número é 0;
   o script usa `1.1.0` no lugar de `0.1.0` só para o spike. Recomendação: definir o esquema de
   versões antes da primeira release.
5. **Tamanho.** ~100 MB instalado e 33–41 MB de instalador, antes da engine Python. Aceitável para
   um aplicativo desktop; reavaliar quando a engine entrar no pacote.
6. **Avisos de terceiros.** O instalador ainda não inclui `NOTICE` nem as licenças das
   dependências (OpenJFX, Spring). Obrigatório antes da primeira release (Fase 08).
7. **Instalação `.deb` frágil fora de um desktop completo.** Se o registro do atalho no menu falhar,
   o pacote inteiro fica sem configurar. Recomendação: na Fase 08, substituir o `postinst` padrão
   (opção `--resource-dir` do `jpackage`) por um que trate a falha do menu como aviso.
