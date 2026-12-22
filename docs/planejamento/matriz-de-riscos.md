# DocGen — Matriz Inicial de Riscos Técnicos e de Segurança

| Campo | Valor |
|---|---|
| Status | **Proposto** — revisar ao fim de cada fase |
| Relacionados | [Arquitetura geral](../arquitetura/arquitetura-geral.md), [Decisões pendentes](../arquitetura/decisoes-pendentes.md), [Plano](plano-de-implementacao.md) |

## Escala

- **Probabilidade (P)** e **Impacto (I)**: 1 = baixo, 2 = médio, 3 = alto.
- **Severidade (S)** = P × I. **6–9: alta**, 3–4: média, 1–2: baixa.
- Responsável por todos os riscos: Bruno Correia (autor e mantenedor).

## Riscos técnicos e de produto

| ID | Risco | P | I | S | Mitigação | Fase de tratamento |
|---|---|---|---|---|---|---|
| R-01 | Empacotar engine Python + JavaFX nos três SOs se mostra inviável ou muito frágil, forçando mudança de arquitetura tardia | 2 | 3 | **6** | Spikes antecipados (D-04, D-09, D-10) com CI em matriz; decidir empacotador com dados medidos. | F02, F04 |
| R-02 | Modelos locais produzem análises e documentos de baixa qualidade ou incorretos | 3 | 2 | **6** | Fatos determinísticos primeiro; IA só para narrativa; resultados como rascunho; prompts versionados; teste de inferência real documentado; comunicar limitações. | F05 |
| R-03 | Repositórios grandes excedem a janela de contexto dos modelos | 3 | 2 | **6** | Limites no guardião; map-reduce; relatório do que foi e não foi analisado. | F05 |
| R-04 | Hardware do usuário insuficiente (sem GPU, pouca RAM) torna a experiência lenta | 3 | 2 | **6** | Detecção de hardware; teste de inferência com medição; catálogo com requisitos; fila de inferência visível; cancelamento. | F05, F06 |
| R-05 | Mudanças de comportamento/API entre versões do Ollama | 2 | 2 | 4 | Versão mínima validada; `OllamaProvider` isolado atrás da interface; testes com servidor simulado; verificação de versão no status. | F05 |
| R-06 | Duplicação de responsabilidades entre Java e Python | 2 | 2 | 4 | Tabela de donos (arquitetura §3); D-05; revisão de PR contra a tabela. | Todas |
| R-07 | Divergência de contrato entre Java e Python | 2 | 2 | 4 | Contrato como fonte da verdade (D-06); exemplos testados nos dois lados; verificação de versão no handshake. | F04 |
| R-08 | Processo Python órfão ou travado após falha da JVM | 2 | 2 | 4 | Vigia de EOF no stdin; shutdown ordenado com fallback; testes de ciclo de vida nos três SOs. | F04 |
| R-09 | Corrupção ou incompatibilidade do arquivo H2 (encerramento abrupto, atualização do H2) | 1 | 3 | 3 | Backup pré-migração; encerramento ordenado; teste de migração a partir de fixtures; instância única. | F03 |
| R-15 | Tempo de inicialização alto (Spring Boot + engine) prejudica a experiência | 2 | 1 | 2 | Tela de carregamento; engine iniciada em paralelo sem bloquear a UI; medir na F02/F04. | F02, F04 |
| R-16 | Testes de UI JavaFX instáveis em CI headless | 2 | 1 | 2 | E2E pela camada de serviços; testes de ViewModel; roteiro manual (D-21). | F06 |
| R-17 | Escopo grande para um único mantenedor; fases se arrastam | 3 | 2 | **6** | Corte de MVP (D-03); fases com critérios de saída; backlog pós-MVP explícito; PRs pequenos. | Todas |
| R-18 | Dependências com licença incompatível com a licença escolhida | 1 | 2 | 2 | Verificação de licença ao adicionar dependência (política em F01-T05). | Todas |
| R-19 | Instaladores sem assinatura bloqueados ou alarmantes no Windows/macOS | 3 | 2 | **6** | Documentar o processo; checksums; decisão de assinatura (D-22). | F08 |
| R-20 | Antivírus classifica a engine empacotada como falso positivo (comum com executáveis Python empacotados) | 2 | 2 | 4 | Medir no spike (D-09); considerar alternativas de empacotamento; documentação. | F04, F08 |

## Riscos de segurança

| ID | Risco | P | I | S | Mitigação (controle em código) | Fase de tratamento |
|---|---|---|---|---|---|---|
| R-10 | Prompt injection em arquivos do repositório leva o modelo a exfiltrar dados ou induzir ação indevida | 3 | 3 | **9** | Modelo sem capacidade de ação (não escreve, não executa, não acessa rede); visualização sem recursos remotos (D-13); conteúdo delimitado como dado; todo resultado é rascunho; ferramentas de chat só pós-MVP com lista permitida e confirmação. | F05, F06, F07 |
| R-11 | Segredos do repositório enviados ao modelo ou persistidos em resultados/logs | 3 | 2 | **6** | Exclusão por nome; redação por conteúdo; relatório de incluídos para o usuário; logs sem conteúdo integral. A detecção é melhor esforço — o modelo é local, o que reduz, mas não elimina, o impacto. | F05 |
| R-12 | Path traversal ou link simbólico leva leitura/escrita para fora da raiz autorizada | 2 | 3 | **6** | `toRealPath` + verificação de contenção; `NOFOLLOW_LINKS`; escrita só em raízes autorizadas; testes adversariais. | F03, F05 |
| R-13 | Sobrescrita ou perda de arquivo do usuário | 2 | 3 | **6** | Escrita apenas com confirmação e diferença; hash esperado; arquivo anterior guardado como versão no banco cifrado (ADR 0010); escrita atômica. | F05, F06 |
| R-14 | Acesso indevido à engine por outro processo local ou página web (DNS rebinding, CSRF para localhost) | 2 | 2 | 4 | Loopback; token de 256 bits por sessão via stdin; validação de `Host`; sem CORS; comparação em tempo constante. | F04 |
| R-21 | Token interno vazado em logs, linha de comando ou mensagens de erro | 1 | 2 | 2 | Token só via stdin; filtro de logs; teste que procura o token nos logs. | F02, F04 |
| R-22 | Execução de código do repositório ou de comando sugerido pela IA | 1 | 3 | 3 | Nenhuma execução na engine nem na análise (manifestos só como dado); varredura estática por `subprocess`/`eval`/`exec`. Desde a B7.2, só comandos que o usuário declarou e aprovou, sem shell (ADR 0015). | F04, F05, F07 |
| R-23 | Arquivos maliciosos derrubam ou travam a análise (arquivos gigantes, zip bombs em anexos, PDFs malformados) | 2 | 2 | 4 | Limites de tamanho e quantidade; timeouts por operação; extração de anexos com limites; erros isolados por arquivo. | F05, pós-MVP |
| R-24 | Dependência comprometida na cadeia de suprimentos (Maven/PyPI) | 1 | 3 | 3 | Lockfiles com hashes; versões fixadas; varredura de vulnerabilidades; poucas dependências, cada uma justificada. | Todas |
| R-25 | Tráfego de rede inesperado viola a promessa de privacidade (ex.: biblioteca com telemetria, recurso remoto em visualização) | 2 | 3 | **6** | Teste automatizado de ausência de tráfego de saída; revisão de dependências; visualização sem recursos remotos. | F05, F06, F07 |
| R-26 | A API local do Ollama, sem autenticação, é usada por terceiros na mesma máquina | 2 | 1 | 2 | Fora do controle do DocGen; documentar; não ampliar a exposição (não configurar o Ollama para escutar fora de loopback — D-23). | F05 |

## Riscos de maior severidade (S ≥ 6)

R-10 (9), R-01, R-02, R-03, R-04, R-11, R-12, R-13, R-17, R-19, R-25 (6).

Os de segurança (R-10 a R-13, R-25) têm controles definidos desde a arquitetura e não dependem de
instruções ao modelo. Os técnicos de maior peso (R-01, R-02, R-17) motivaram a decisão D-04
(spikes e esqueleto antecipados, decidida em 2026-12-10) e a recomendação D-03 (corte do MVP).
