# ADR 0002 — Aplicação desktop JavaFX com Spring Boot

| Campo | Valor |
|---|---|
| Status | **Substituído por [0011](0011-plataforma-cli-first-com-gui-web.md)** (2026-12-19); aceito em 2026-12-10 |
| Data | 2026-12-10 |
| Autor | Bruno Correia |
| Decisões relacionadas | D-01, D-10, D-12, D-18 (decididas em 2026-12-10); pendentes: D-13, D-21 |

## Contexto

O documento mestre define JavaFX como interface (sem Electron, sem interface web como produto
principal) e exige que a interface e o backend Spring Boot rodem **na mesma JVM**, evitando
processos desnecessários.

Pontos técnicos que a decisão precisa resolver:

- JavaFX e Spring Boot têm cada um seu próprio ciclo de vida de inicialização.
- A thread de aplicação do JavaFX não pode ser bloqueada por I/O.
- O backend precisa continuar testável sem interface gráfica.
- Spring Boot não é projetado para rodar como módulo JPMS nomeado.

## Decisão

1. **Dois módulos Maven:** `docgen-desktop` (JavaFX, ponto de entrada) depende de
   `docgen-backend` (Spring Boot). O backend **não** declara dependência de JavaFX; a separação
   é garantida pelo compilador.
2. **Integração de ciclo de vida:**
   - uma classe de lançamento que **não** estende `javafx.application.Application` é o `main`
     (evita o erro de "componentes do JavaFX ausentes" ao rodar a partir do classpath);
   - `Application.init()` cria o contexto Spring (fora da thread da UI);
   - `Application.start()` obtém a janela principal a partir de beans do contexto;
   - `Application.stop()` fecha o contexto Spring, o que encerra a engine Python e o banco
     de forma ordenada.
3. **Aplicação no classpath** (não modular), por compatibilidade com Spring Boot.
4. **API interna = serviços de aplicação Java** chamados em processo pelo desktop. Não há
   HTTP entre interface e backend.
5. **Sem servidor web no Java** (`web-application-type=none`): Spring Web e Spring Security não
   são incluídos enquanto não houver superfície HTTP no Java. O cliente da engine usa
   `java.net.http.HttpClient` (JDK). Esta alteração da lista de tecnologias do documento mestre
   foi **aprovada pelo autor em 2026-12-10 (D-01)**. A reintrodução de Spring Web/Security exige
   novo ADR com o consumidor externo que a justifique.
6. **Padrão de UI:** MVVM leve (View ↔ ViewModel ↔ serviço de aplicação). ViewModels não contêm
   regra de negócio.
7. **Threads:** nenhuma chamada a serviço que faça I/O ocorre na thread JavaFX; resultados voltam
   à UI via `Platform.runLater`. I/O em executor dedicado (candidato: threads virtuais do Java 21).
8. **i18n desde o início** com `ResourceBundle` (D-18).
9. **Instância única:** a aplicação adquire um bloqueio de arquivo na pasta de dados; uma
   segunda instância informa o usuário e encerra (também protege o H2 — ADR 0003).

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Backend Spring Boot em processo separado, UI JavaFX como cliente HTTP | Contraria o requisito de mesma JVM; acrescenta um processo, uma porta e autenticação sem benefício. |
| JavaFX sem Spring (injeção manual) | Perde Spring Data, Flyway integrado, configuração e testes de integração do Spring definidos no documento mestre. |
| Aplicação modular (JPMS) | Suporte do Spring Boot a módulos nomeados é limitado; custo alto de configuração sem ganho para o produto. |
| Electron / UI web | Excluídos pelo documento mestre. |
| Spring Web com servidor embutido e Spring Security | Nenhum fluxo exige que o Java aceite conexões; abriria uma porta e exigiria autenticação sem benefício. Rejeitado em D-01 (2026-12-10). |

## Consequências

**Positivas**

- Um único processo Java; chamadas UI → backend sem serialização.
- Backend testável com testes Spring sem UI; testes ponta a ponta pela camada de serviços.
- Encerramento ordenado concentrado em um ponto (`stop()` → fechamento do contexto).

**Negativas / custos**

- Inicialização do Spring Boot aumenta o tempo de abertura; é necessário exibir tela de
  carregamento e medir o tempo (meta a definir na Fase 02).
- JavaFX no classpath exige cuidado no empacotamento (D-10); coberto pelo spike da Fase 02.
- Testes automatizados de UI JavaFX em CI headless são frágeis (D-21).

## Critérios de validação

- `docgen-backend` compila e passa nos testes sem nenhum artefato JavaFX no classpath.
- Teste de ciclo de vida: abrir e fechar a aplicação encerra o contexto Spring, libera o
  bloqueio de instância e não deixa processo Python órfão.
- Nenhuma porta TCP aberta pelo processo Java em execução normal (D-01) — verificável em teste.
- A thread JavaFX não executa I/O (verificação por revisão e por asserção em modo de desenvolvimento).
