# Changelog do contrato da API local

Formato: cada versão lista o motivo, os endpoints afetados e se a mudança é compatível
([convenções §1](api-conventions.md#1-versão-e-compatibilidade)). Toda entrada é avisada ao
responsável pelo Frontend antes do merge.

## 0.1.1-draft — 2026-12-19

**Motivo:** a implementação de `SystemStatusService` e `ProjectInspectionService` (fase B2) fixou
regras que o rascunho não dizia. Só descrições mudaram; nenhum campo, tipo ou valor de enum.

**Schemas afetados:**

- `SystemStatus.overall`: a regra de cálculo. `DOWN` só quando `database` ou `keyVault` está
  `DOWN`; `DEGRADED` quando qualquer componente está `DOWN` ou `DEGRADED`; componentes `DISABLED`
  não rebaixam o estado.
- `ComponentState`: o significado de cada valor; `DISABLED` não é falha.
- `ProjectInspection.excluded`: a contagem é de caminhos, não de arquivos. Uma pasta excluída
  (`node_modules`, `.git`) conta uma vez.

**Endpoints afetados:** `GET /system/status`, `GET /projects/{projectId}/inspection`.

**Compatibilidade:** compatível (PATCH). Para o Frontend: o engine `DISABLED` sozinho não torna o
estado geral `DEGRADED`, então a tela não deve tratá-lo como alerta. Os mesmos documentos saem de
`docgen status -o json` e `docgen project inspect -o json`.

## 0.1.0-draft — 2026-12-19

**Motivo:** primeiro rascunho, publicado antes da implementação para o Frontend trabalhar com mocks
em paralelo (roadmap do backend, tarefa B1-T5).

**Endpoints:**

- System: `GET /system/health`, `GET /system/version`, `GET /system/status`, `POST /session`,
  `DELETE /session`.
- Projects: `GET /projects`, `POST /projects`, `GET /projects/{projectId}`,
  `PATCH /projects/{projectId}`, `DELETE /projects/{projectId}`,
  `GET /projects/{projectId}/inspection`.
- Tasks: `GET /tasks`, `POST /tasks`, `GET /tasks/{taskId}`, `GET /tasks/{taskId}/transitions`,
  `GET /tasks/{taskId}/plan`, `POST /tasks/{taskId}/approve`, `POST /tasks/{taskId}/reject`,
  `POST /tasks/{taskId}/cancel`, `POST /tasks/{taskId}/resume`.
- Agents: `GET /agents`.
- Events: `GET /events` (SSE).

**Compatibilidade:** não se aplica (primeira versão). Todas as operações são `x-status: draft`.
