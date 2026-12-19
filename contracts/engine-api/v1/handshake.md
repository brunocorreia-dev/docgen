# Handshake da engine (v1)

O handshake acontece **antes** de qualquer requisição HTTP, pelos canais padrão do processo
iniciado pelo Java. Os esquemas JSON estão em `openapi.yaml` (`components.schemas`).

## 1. Java → engine (stdin)

Logo após iniciar o processo, o Java escreve **uma linha** JSON no stdin da engine, terminada por
`\n`, e mantém o stdin aberto:

```json
{"token": "<64 caracteres hexadecimais>"}
```

- Esquema: `HandshakeInput`. Exemplo: [`examples/handshake-input.json`](examples/handshake-input.json).
- Desde a 1.2, a linha pode trazer `ollama_url`, o endereço do Ollama local
  (exemplo: [`examples/handshake-input-ollama.json`](examples/handshake-input-ollama.json)). Só
  endereços de loopback são aceitos (D-23); outro endereço faz a engine responder `failed` com
  `VALIDATION_ERROR`. Sem o campo, vale `http://127.0.0.1:11434`.
- O token tem 256 bits (32 bytes aleatórios gerados com `SecureRandom`), codificado em hexadecimal.
- O token nunca é passado por argumento de linha de comando nem por variável de ambiente.
- **EOF no stdin** significa que o processo Java terminou: a engine deve encerrar.
- A engine **ignora `SIGINT`** (no Windows, o `CTRL_C_EVENT`). O Ctrl+C de um terminal chega a
  todos os processos do grupo em primeiro plano, inclusive à engine filha do Java. Quem decide é o
  Java: ele cancela a operação em andamento (`POST /v1/operations/{id}/cancel`) e depois fecha o
  stdin. Se a engine morresse com o sinal, a operação terminaria como stream interrompido, e não
  como cancelamento registrado. `SIGTERM` continua encerrando a engine normalmente.

## 2. Engine → Java (stdout)

Depois de abrir o socket em `127.0.0.1` na porta 0, a engine escreve **uma linha** JSON como
primeira linha do stdout:

```json
{"event": "ready", "port": 53817, "engine_version": "0.1.0", "contract_version": "1.3"}
```

- Esquema: `HandshakeReady`. Exemplo: [`examples/handshake-ready.json`](examples/handshake-ready.json).
- Se não conseguir iniciar, escreve `HandshakeFailed` (`{"event": "failed", "code": ..., "message": ...}`) e termina com código diferente de zero.
- Depois do handshake, stdout e stderr são usados apenas para logs.

## 3. Validação pelo Java

1. A linha é JSON válido e segue `HandshakeReady`; caso contrário, o processo é encerrado.
2. `contract_version` tem o mesmo MAJOR suportado pelo Java (`1`); caso contrário, o processo é
   encerrado com o erro `CONTRACT_MISMATCH` registrado.
3. O Java chama `GET /v1/health` com o token; só então a engine é considerada disponível.
4. Todo o processo tem prazo máximo configurável.
