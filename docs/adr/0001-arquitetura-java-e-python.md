# ADR 0001 — Arquitetura tecnológica Java e Python

| Campo | Valor |
|---|---|
| Status | **Aceito** (2026-12-10) |
| Data | 2026-12-10 |
| Autor | Bruno Correia |
| Decisões relacionadas | D-01, D-11 (decididas em 2026-12-10); pendente: D-05 |

## Contexto

O DocGen precisa ao mesmo tempo de:

- uma aplicação desktop robusta, com persistência, controle de estado, segurança de
  arquivos e ciclo de vida de processos;
- um ecossistema de IA e processamento de texto (clientes de LLM, extração de documentos,
  análise de código, validação de saídas estruturadas).

O ecossistema Java é forte no primeiro grupo (Spring, JavaFX, JDBC, empacotamento com
`jpackage`). O ecossistema Python é o mais amplo no segundo. O documento mestre define Java
como infraestrutura principal e Python como camada de inteligência.

O risco central de uma arquitetura em duas linguagens é a **duplicação de
responsabilidades** e a **ambiguidade sobre quem manda no estado**.

## Decisão

1. **Java 21** é a infraestrutura principal e a **autoridade sobre o estado** da aplicação:
   interface, persistência, operações, configurações, arquivos, segurança e ciclo de vida da
   engine Python.
2. **Python (≥ 3.12, versão exata em D-11)** é uma **engine especializada sem estado
   persistente**: integração com modelos, análise, processamento de documentos, pipelines e
   validação de saídas de IA.
3. Cada responsabilidade tem **um único dono**, conforme a tabela da
   [arquitetura geral §3](../arquitetura/arquitetura-geral.md#3-responsabilidades-por-camada).
   Em particular, recomenda-se que somente o Java acesse os arquivos do usuário (D-05).
4. A engine **nunca** acessa o banco H2, **nunca** chama o Java e **nunca** inicia trabalho
   sem requisição autenticada do Java.
5. A integração entre as linguagens ocorre exclusivamente por um **contrato versionado**
   (ADR 0004); nenhum lado depende de tipos internos do outro.
6. Funcionalidades sem IA (projetos, navegação, leitura e edição de documentos) funcionam com a
   engine indisponível.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Tudo em Java (ex.: cliente HTTP do Ollama em Java, extração de documentos com bibliotecas Java) | Viável tecnicamente, mas contraria a definição do documento mestre e abre mão do ecossistema Python para análise e IA, onde estão as bibliotecas mais maduras de processamento de texto. |
| Tudo em Python (UI com Qt/Tk, persistência com SQLite) | Contraria a definição do documento mestre; empacotamento de UI Python multiplataforma é menos previsível que JavaFX + jpackage. |
| Python como controlador e Java como serviço | Inverte a autoridade definida no documento mestre e coloca o estado no processo que roda conteúdo menos controlado (saídas de modelo). |
| Java e Python no mesmo processo (ex.: GraalPy, JEP) | Acoplamento forte, compatibilidade limitada de bibliotecas nativas Python, e uma falha da camada Python derrubaria a aplicação. |

## Consequências

**Positivas**

- Fronteira clara de confiança: o processo que interage com modelos e conteúdo não confiável
  não tem acesso direto a disco nem banco.
- Cada linguagem é usada onde seu ecossistema é mais forte.
- A engine pode ser testada isoladamente com um provedor falso.

**Negativas / custos**

- Dois toolchains, dois conjuntos de testes, dois empacotamentos — maior custo de manutenção
  para um único autor.
- Comunicação entre processos acrescenta latência, serialização e modos de falha (engine
  indisponível, versão incompatível).
- Distribuição precisa empacotar um runtime Python (D-09) — principal risco técnico (R-01).

## Critérios de validação

- O módulo Python não contém driver JDBC/H2 nem código de leitura do repositório do usuário
  (verificável por revisão e por teste que confirma ausência dessas dependências).
- Teste de integração: com a engine desligada, criar/abrir projeto e editar documento funcionam.
- Todo tráfego Java ↔ Python passa por rotas descritas em `contracts/engine-api/v1`.
