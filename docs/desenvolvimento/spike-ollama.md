# Spike — API do Ollama (EP04-T01)

| Campo | Valor |
|---|---|
| Data | 2026-12-11 |
| Decisões relacionadas | D-16, D-17, D-23, D-24, [ADR 0005](../adr/0005-local-first-e-integracao-ollama.md) |
| Código | [`docgen-ai/src/docgen_ai/providers/ollama.py`](../../docgen-ai/src/docgen_ai/providers/ollama.py) |
| Testes | `tests/unit/test_ollama_provider.py`, `tests/integration/test_no_egress.py`, `tests/manual/test_real_ollama.py` |

## Perguntas

1. Quais rotas do Ollama o DocGen usa, com quais campos?
2. O Ollama aceita saída estruturada (JSON Schema) no chat?
3. Como cancelar uma geração ou um download?
4. Existe API para listar a biblioteca pública de modelos (D-16)?

## Fonte e limites desta verificação

A verificação foi feita contra a documentação oficial da API no repositório do Ollama
(`docs/api.md`, ramo `main`, lida em 2026-12-11). O ambiente onde a Fase 05 foi implementada não
tinha Ollama instalado nem acesso ao `ollama.com`, então **nenhum modelo real foi executado**
nesta rodada. O que cobre essa lacuna:

- `tests/unit/test_ollama_provider.py`: o provedor contra um Ollama simulado
  (`httpx2.MockTransport`), com os formatos de resposta da documentação.
- `tests/integration/test_no_egress.py`: a engine real, sob um *audit hook* que recusa conexões
  fora de loopback, contra um Ollama simulado em sockets reais de loopback.
- `tests/manual/test_real_ollama.py` (marcador `ollama`, fora do CI): o mesmo fluxo contra um
  Ollama real. **Pendente de execução** numa máquina com Ollama; o README da engine descreve
  como rodar. É o critério 4 da Fase 05.

## Resultados

| Pergunta | Resposta | Onde está no código |
|---|---|---|
| Status | `GET /api/version` → `{"version": ...}` | `OllamaProvider.status` |
| Modelos instalados | `GET /api/tags` → `models[]` com `name`, `size`, `modified_at`, `digest`, `details` | `list_models` |
| Detalhes | `POST /api/show` com `{"model"}`; `details`, `model_info.<arq>.context_length`, `capabilities`, `licenses` (lista; `license` está obsoleto) | `model_details` |
| Remoção | `DELETE /api/delete` com `{"model"}`; 404 se o modelo não existe | `delete_model` |
| Download | `POST /api/pull` com `{"model", "stream": true}`; linhas com `status`, `total`, `completed`; termina com `success` | `pull_model` |
| Chat | `POST /api/chat` com `messages`, `options` (`temperature`, `num_ctx`, `seed`), `stream` | `chat` |
| Saída estruturada | `format` aceita `"json"` ou um JSON Schema | pipelines com saída validada |
| Cancelamento | Não há rota de cancelamento: fechar a conexão interrompe a geração. Um download interrompido é **retomado de onde parou** na próxima chamada, e chamadas simultâneas compartilham o progresso | `runner.py` (cancelamento) |
| Catálogo público (D-16) | Nenhuma rota lista a biblioteca pública. A documentação só aponta para a página de busca do site (`ollama.com/search`), que não é API | — |

## Consequências

- **D-16:** confirmada a ausência de API de catálogo. A recomendação (catálogo curado e versionado
  em `infrastructure/catalog/`) continua de pé, mas o arquivo **não foi criado**: cada entrada
  precisa de tamanho, memória estimada e licença verificados na fonte, com data, e isso não
  pôde ser feito sem acesso ao site. Fica para a Fase 06, antes da tela de modelos.
- **Downloads cancelados:** como o Ollama guarda as partes baixadas, cancelar não apaga o que já
  veio. A interface deve dizer isso e oferecer "remover" se o usuário quiser liberar espaço.
- **Modelos com raciocínio (`think`):** o campo `thinking` das respostas é ignorado; só `content`
  é lido. Nada foi enviado para ligar ou desligar o raciocínio.
- **Loopback (D-23):** o endereço do Ollama só é aceito em loopback, nos dois lados (Java valida
  `docgen.engine.ollama-url`; a engine valida o `ollama_url` do handshake).
