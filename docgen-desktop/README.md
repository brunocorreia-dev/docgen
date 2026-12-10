# docgen-desktop

Interface JavaFX e ponto de entrada da aplicação DocGen. Inicia e encerra o contexto Spring do
`docgen-backend` na mesma JVM (ADR 0002).

**Status:** vazio. A implementação começa na Fase 02 (EP-01) e a interface completa na Fase 06 (EP-09).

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
