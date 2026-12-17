# Roteiro de Teste de Usabilidade Pré-Release (5–8 desenvolvedores)

Este roteiro complementa as métricas locais gravadas em `Configurações → Uso e diagnóstico local`
para validar a experiência real antes da tag `v0.1`.

## Preparação

- Máquina limpa do participante (Linux, macOS ou Windows) com Ollama instalado à parte (ou sem
  Ollama, se o objetivo for testar o fluxo de orientação inicial).
- Um repositório pessoal pequeno/médio do próprio participante (30 a 500 arquivos).
- Não ajudar o participante durante as tarefas, exceto se ficar completamente bloqueado por > 3 min
  (anotar o bloqueio).

## Tarefas cronometradas

1. **Instalação e configuração inicial (meta: < 5 min):**
   - Abrir o DocGen, conferir se o Ollama é detectado e definir um modelo padrão.
   - Observar: o participante entendeu os avisos de origem/tamanho do modelo e os *Primeiros passos*?
2. **Cadastro de projeto e análise de código (meta: < 4 min):**
   - Cadastrar o repositório local, listar arquivos excluídos e rodar a primeira análise.
   - Observar: ficou claro o que foi enviado ao modelo e o que foi excluído/mascarado?
3. **Geração, edição e aplicação segura de documento (meta: < 5 min):**
   - Gerar `README.md`, fazer uma pequena edição manual, visualizar a diferença e aplicar (ou
     exportar) o arquivo.
   - Observar: o participante entendeu por que a escrita no repositório vem bloqueada por padrão e
     como ativá-la ou exportar?
4. **Requisitos e revisão por IA (meta: < 4 min):**
   - Cadastrar 3 requisitos, rodar a revisão por IA, aceitar 1 sugestão e gerar `REQUIREMENTS.md`.
5. **Diagnóstico anônimo:**
   - Ir em *Configurações → Uso e diagnóstico local → Visualizar relatório anônimo* e confirmar se o
     participante se sente seguro ao inspecionar o JSON antes de compartilhá-lo voluntariamente.

## Coleta ao final da sessão

1. Exportar (com consentimento do participante) o `docgen-diagnostics.json`.
2. Aplicar o questionário **SUS (System Usability Scale — 10 perguntas, escala 1–5)** e registrar
   os 3 maiores pontos de fricção observados.
3. Conferir contra as metas de Go/No-Go em
   [especificação de métricas locais](../superpowers/specs/2026-12-16-metricas-locais-usabilidade-design.md).
