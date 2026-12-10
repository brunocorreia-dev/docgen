# ADR 0007 — Versões fixadas da engine Python (Fase 04)

| Campo | Valor |
|---|---|
| Status | Proposto |
| Data | 2026-12-10 |
| Autor | Bruno Correia |
| Decisões pendentes relacionadas | D-08, D-09, D-11, [D-25](../arquitetura/decisoes-pendentes.md#d-25) |

## Contexto

A Fase 04 criou a engine `docgen-ai` (ADR 0004). O D-08 escolheu o uv para o ambiente e o
lockfile; o D-09, o PyInstaller para o empacotamento; o D-11 manda fixar as versões no início
de cada fase. Este ADR registra as versões em uso e as licenças do que vai dentro da engine
empacotada, como o ADR 0006 faz para o lado Java.

Verificação feita em 2026-12-10 (metadados do PyPI e `uv tree`):

- **Python:** a engine foi implementada e testada com o 3.13. O 3.14 é a versão estável mais
  recente que o uv 0.11.32 oferece (3.14.6). O pydantic-core e o PyYAML publicam wheels para o
  3.14, e o PyInstaller declara suporte a ele. Num teste em cópia separada, no Linux, ruff, mypy,
  os 105 testes, o build com PyInstaller e os testes de integração contra o binário passaram com
  o 3.14. A troca está em aberto na D-25.
- **FastAPI 0.167 depende de `opentelemetry-api`** e traz telemetria embutida, que pode exportar
  dados por OTLP quando configurada por variáveis de ambiente e com o SDK instalado. O SDK não está
  no lock. Mesmo assim, a engine desliga essa telemetria no construtor do FastAPI, e o Java não
  passa `OTEL_*` nem `FASTAPI_*` ao processo (PRs #18 e #19).

## Decisão

1. Versões fixadas em `docgen-ai/.python-version`, `pyproject.toml` e `uv.lock`:

   | Componente | Versão | Licença | Uso |
   |---|---|---|---|
   | CPython | 3.13 (`>=3.13,<3.14`) | PSF-2.0 | Execução (embutido pelo PyInstaller) |
   | uv | 0.11.32 | Apache-2.0 ou MIT | Desenvolvimento e CI |
   | fastapi | 0.167.0 | MIT | Execução |
   | starlette | 1.10.0 | BSD-3-Clause | Execução |
   | uvicorn (sem extras) | 0.56.0 | BSD-3-Clause | Execução |
   | h11 | 0.16.0 | MIT | Execução |
   | pydantic / pydantic-core | 2.14.4 / 2.50.5 | MIT | Execução |
   | anyio, annotated-types, annotated-doc, typing-inspection | 4.16.0, 0.8.0, 0.0.7, 0.4.5 | MIT | Execução |
   | click, idna | 8.5.1, 3.21 | BSD-3-Clause | Execução |
   | typing-extensions | 4.16.0 | PSF-2.0 | Execução |
   | opentelemetry-api | 1.46.1 | Apache-2.0 | Execução (exigido pelo FastAPI; telemetria desligada) |
   | pyinstaller | 6.22.3 | GPL-2.0 ou posterior, com exceção para o bootloader | Empacotamento |
   | pyinstaller-hooks-contrib | 2026.11 | GPL-2.0 / Apache-2.0 (conforme o tipo de hook) | Empacotamento |
   | pytest, pytest-cov, ruff, mypy, httpx2, jsonschema, pyyaml | ver `uv.lock` | MIT / Apache-2.0 / BSD | Só desenvolvimento |

2. **uvicorn sem extras** (`uvicorn`, não `uvicorn[standard]`): sem `uvloop`, `httptools`,
   `websockets` nem `watchfiles`. A engine usa `h11`, laço `asyncio` e nenhum WebSocket, e os
   extras só aumentariam o pacote e a superfície.
3. **PyInstaller em pasta única** (`--onedir`), não em arquivo único: sem extração para uma pasta
   temporária a cada início, nada fica para trás se o processo for morto, e há menos falsos
   positivos de antivírus no Windows.
4. **Ao mudar de versão:** PR do segmento Python, com `uv lock`, CI verde nos três sistemas
   (testes, pacote e testes de integração contra o binário) e a nova versão registrada aqui.
   O Dependabot abre PR só para dependências com vulnerabilidade conhecida.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Python 3.12 | Linha mais antiga; o documento mestre pede 3.12 ou superior, e 3.13 e 3.14 funcionam. |
| Python 3.14 | Viável pelo teste descrito no contexto; a troca é a D-25 e depende do autor. |
| `uvicorn[standard]` | Dependências nativas a mais, sem uso pela engine. |
| PyInstaller `--onefile` | Extração a cada início; resíduos em `/tmp` se o processo morrer; mais alertas de antivírus. |
| Nuitka | Compilação mais lenta e mais complexa; o PyInstaller atendeu nos três SOs (D-09). |

## Consequências

**Positivas**

- Build reproduzível: o `uv.lock` fixa versões e hashes, e o CI usa `uv sync --locked`.
- Licenças de execução permissivas (MIT, BSD, Apache-2.0, PSF), compatíveis com Apache-2.0.
- A exceção do bootloader do PyInstaller permite distribuir o executável gerado sob a licença do
  DocGen.

**Negativas / custos**

- Engine de 35 a 50 MB por SO (Python embutido).
- A dependência do FastAPI no `opentelemetry-api` entra no pacote, embora não seja usada.
- Os avisos de terceiros (`NOTICE`) do lado Python ainda precisam entrar no instalador (Fase 08),
  junto com os do lado Java (ADR 0006).

## Critérios de validação

- `uv sync --locked`, `ruff`, `mypy` e `pytest` passam nos três sistemas (CI `python.yml`).
- `pip-audit` sem vulnerabilidades conhecidas no export do lock (CI `python.yml`) e o
  OSV-Scanner lendo o `uv.lock` na varredura de 8 em 8 horas (`security.yml`).
- A engine empacotada passa nos testes de integração nos três sistemas e é iniciada pelo app
  instalado (`smoke-test.sh`).
