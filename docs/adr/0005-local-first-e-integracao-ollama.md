# ADR 0005 — Estratégia local-first e integração com Ollama

| Campo | Valor |
|---|---|
| Status | **Aceito** (2026-12-10) |
| Data | 2026-12-10 |
| Autor | Bruno Correia |
| Decisões pendentes relacionadas | D-15, D-16, D-17, D-23, D-24 |

## Contexto

Privacidade e gratuidade são princípios do produto: projetos, documentos e conversas não podem
sair da máquina e nenhuma funcionalidade pode depender de serviço pago. O documento mestre define
o Ollama como mecanismo inicial de execução de modelos locais e exige uma abstração que permita
outros mecanismos locais no futuro.

Fatos relevantes sobre o Ollama (a revalidar na versão fixada na Fase 05):

- expõe API HTTP local, por padrão em `127.0.0.1:11434`, **sem autenticação**;
- oferece rotas para versão, modelos instalados, detalhes, modelos carregados, download (com
  progresso em streaming), remoção, geração e chat (com streaming);
- aceita esquema JSON para saídas estruturadas em versões recentes;
- o download de modelos acessa o registro de modelos na internet.

## Decisão

1. **Nenhum provedor remoto de LLM.** O código não contém clientes de APIs de IA em nuvem.
2. **Interface `ModelProvider` na engine** com as capacidades: status/versão, listar instalados,
   detalhes, baixar (progresso; cancelamento quando suportado), remover, conversar/gerar em
   streaming, saída estruturada. A interface é definida pelo que os pipelines **precisam**, não
   espelhando a API do Ollama.
3. **`OllamaProvider`** é a primeira implementação; **`FakeProvider`** é implementação de teste
   com respostas programáveis (inclusive inválidas e lentas).
4. **Somente a engine fala com o Ollama.** Endereço configurável, mas restrito a loopback na v1 (D-23).
5. **Download de modelo só por ação do usuário**, depois de exibir nome, tag, tamanho informado
   pela fonte, origem e requisitos estimados. Nenhum download automático, nem em segundo plano.
   Essa é a única comunicação externa prevista.
6. **Recomendações verificáveis:** hardware detectado pelo Java (D-15) + catálogo curado com fonte
   e data (D-16). A interface mostra os dados usados na recomendação e trata VRAM não detectada
   como "desconhecida", nunca como estimativa silenciosa. Nenhuma promessa de desempenho sem medição;
   o "teste de inferência" mede e exibe tempo e tokens por segundo na máquina do usuário.
7. **Saídas estruturadas:** esquema enviado ao provedor quando suportado; validação obrigatória
   com Pydantic; até N novas tentativas; falha explícita (`OUTPUT_INVALID`) depois disso.
8. **Prompts versionados** na engine; cada resultado registra versão do prompt, modelo e parâmetros.
9. **Conteúdo não confiável delimitado:** conteúdo do repositório e de anexos é inserido no prompt
   em blocos delimitados e rotulados como dados. Isso **reduz** mas não elimina prompt injection; a
   proteção real é arquitetural: o modelo não tem capacidade de escrever arquivos, executar
   comandos ou acessar rede, e todo resultado é rascunho revisado por humano.
10. **Uma inferência por vez** por padrão (D-24).
11. **Instalação do Ollama:** detectar e orientar; não embutir (D-17).

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| llama.cpp embutido diretamente | Controle total e sem dependência externa, mas exige compilar/distribuir binários com aceleração por GPU para cada SO — custo alto para a v1. Candidato natural a segundo provedor. |
| Provedores remotos opcionais | Excluídos pelo documento mestre (privacidade e gratuidade). |
| Acoplar pipelines diretamente ao cliente do Ollama | Impediria novos provedores e testes com provedor falso. |

## Consequências

**Positivas**

- Dados do usuário não saem da máquina; custo zero de uso.
- Pipelines testáveis sem modelo real.
- Troca ou adição de provedor sem reescrever pipelines.

**Negativas / custos**

- Qualidade e velocidade dependem do hardware do usuário e de modelos menores que os de nuvem (R-02).
- Dependência de um componente instalado pelo usuário, com versões e comportamento fora do
  controle do DocGen (R-05).
- A API local do Ollama não tem autenticação; outros processos locais também podem usá-la. O
  DocGen não aumenta essa exposição, mas também não a resolve.

## Critérios de validação

- Teste de pipeline com `FakeProvider` cobrindo: sucesso, saída inválida com nova tentativa,
  saída inválida persistente, timeout, cancelamento.
- Teste de "sem tráfego de saída": durante análise e geração com `FakeProvider`, nenhuma conexão
  é aberta para endereços fora de loopback.
- Download de modelo só é chamado a partir de uma ação explícita da interface, com confirmação
  (teste do serviço de aplicação).
- Configuração de endereço do Ollama rejeita hosts que não sejam de loopback (teste).
