# ADR 0006 — Versões fixadas da fundação Java (Fase 02)

| Campo | Valor |
|---|---|
| Status | **Aceito** (2026-12-10) |
| Data | 2026-12-10 |
| Autor | Bruno Correia |
| Decisões pendentes relacionadas | D-10, D-11, D-20 |

## Contexto

A D-11 determina fixar, no início de cada fase, a versão estável mais recente compatível com o
Java 21. A Fase 02 começa a usar Spring Boot, JavaFX e os plugins de qualidade do D-20, então
essas versões precisam ser escolhidas e registradas.

Para o JavaFX, a versão mais recente não serve. Cada linha do OpenJFX é compilada para uma
versão mínima do Java. Verificação feita em 2026-12-10, lendo o *major version* das classes
publicadas no Maven Central:

| OpenJFX | Major version das classes | Java mínimo |
|---|---|---|
| 21.0.13.1 | 61 | 17 |
| 23.0.2 | 65 | 21 |
| 24.0.2 | 66 | 22 |
| 27.0.1 | 69 | 25 |

Com Java 21 (ADR 0001), as linhas 24 e posteriores não rodam. Sobram a 21 (LTS) e a 23 (sem
suporte de longo prazo, sem novas atualizações).

## Decisão

1. Versões fixadas no `pom.xml` raiz:

   | Componente | Versão | Licença | Uso |
   |---|---|---|---|
   | Spring Boot (parent) | 4.2.1 (era 4.2.0; ver [Atualizações](#atualizações)) | Apache-2.0 | Execução |
   | OpenJFX (`javafx-controls`) | 21.0.13.1 | GPLv2 + Classpath Exception | Execução |
   | Maven (via Wrapper 3.3.4) | 3.9.11 | Apache-2.0 | Build |
   | spotless-maven-plugin / google-java-format | 3.12.0 / 2.0.0 | Apache-2.0 | Build |
   | jacoco-maven-plugin | 0.8.16 | EPL-2.0 | Build |
   | maven-enforcer-plugin | 3.7.0 | Apache-2.0 | Build |
   | javafx-maven-plugin | 0.0.8 | Apache-2.0 | Desenvolvimento |

2. **JavaFX na linha 21 LTS.** Acompanha o Java 21 LTS e continua recebendo correções; a 23 traria
   recursos mais novos, mas sem atualizações de segurança.
3. O JavaFX entra no instalador dentro do runtime gerado pelo `jlink` (D-10). Os módulos do JDK
   são calculados pelo `jdeps` no momento do empacotamento, mais `javafx.controls`,
   `java.logging` e `jdk.localedata` (apenas `en` e `pt`).
4. Ao mudar de versão: a atualização é um PR do segmento Java, com o build completo verde nos três
   sistemas e a nova versão registrada aqui.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| OpenJFX 23.0.2 | Linha sem suporte; deixaria de receber correções de segurança. |
| OpenJFX 24+ | Exige Java 22 ou superior; contraria o ADR 0001. |
| Migrar para Java 25 LTS agora, para usar o JavaFX mais recente | Troca de tecnologia definida no documento mestre; exige aprovação própria. Fica como opção futura. |
| Versões por intervalo (`[4.2,5)`) | Builds não reproduzíveis. |

## Consequências

**Positivas**

- Build reproduzível; todas as versões verificadas no Maven Central em 2026-12-10.
- Runtime e interface em linhas LTS.
- Todas as licenças são compatíveis com a distribuição sob Apache-2.0. A *Classpath Exception*
  do OpenJFX permite distribuí-lo junto com o aplicativo sem que o DocGen herde a GPL.

**Negativas / custos**

- Recursos do JavaFX posteriores à linha 21 ficam indisponíveis até uma eventual migração para o
  Java 25.
- O `NOTICE` e os avisos de terceiros do instalador ainda precisam ser montados antes da primeira
  release (Fase 08).

## Critérios de validação

- `./mvnw verify` passa nos três sistemas com estas versões (CI `java.yml`).
- O Maven Enforcer exige Java `[21,22)` e Maven `3.9+`.
- O runtime do `jlink` contém `javafx.controls` e o app empacotado passa no teste de fumaça.

## Atualizações

| Data | Mudança | Motivo |
|---|---|---|
| 2026-12-21 | Spring Boot 4.2.0 → 4.2.1 | Traz o Tomcat 11.0.30. O 11.0.27, que vinha com o 4.2.0, tem o CVE-2026-118028 (`RewriteValve`), que o OSV classifica como crítico. O DocGen não usa essa válvula, mas a versão afetada iria no pacote. |
