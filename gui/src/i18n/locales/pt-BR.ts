import type { TranslationKey } from './en-US';

export const ptBR: Record<TranslationKey, string> = {
  // Navegação e Grupos
  'nav.group.Workspace': 'Espaço de Trabalho',
  'nav.group.Engineering': 'Engenharia',
  'nav.group.Knowledge': 'Conhecimento',
  'nav.group.System': 'Sistema',
  'nav.overview': 'Visão Geral',
  'nav.projects': 'Projetos',
  'nav.tasks': 'Tarefas',
  'nav.approvals': 'Aprovações',
  'nav.executions': 'Execuções',
  'nav.agents': 'Agentes',
  'nav.reviews': 'Revisões',
  'nav.architecture': 'Arquitetura',
  'nav.documentation': 'Documentação e Ajuda',
  'nav.memory': 'Memória',
  'nav.models': 'Modelos',
  'nav.diagnostics': 'Diagnóstico',
  'nav.settings': 'Configurações',

  // Ações e rótulos comuns
  'common.refresh': 'Atualizar',
  'common.retry': 'Tentar novamente',
  'common.reconnect': 'Reconectar',
  'common.cancel': 'Cancelar',
  'common.confirm': 'Confirmar',
  'common.save': 'Salvar alterações',
  'common.saving': 'Salvando…',
  'common.close': 'Fechar',
  'common.search': 'Pesquisar',
  'common.clear': 'Limpar',
  'common.reset': 'Restaurar',
  'common.copy': 'Copiar',
  'common.copied': 'Copiado',
  'common.loading': 'Carregando…',
  'common.back': 'Voltar',
  'common.next': 'Avançar',
  'common.previous': 'Anterior',
  'common.finish': 'Concluir',
  'common.skip': 'Pular por agora',
  'common.allProjects': 'Todos os projetos do workspace',
  'common.scopeAll': 'escopo: todos os projetos',
  'common.projectPrefix': 'projeto: {name}',
  'common.available': 'Disponível',
  'common.degraded': 'Degradado',
  'common.unavailable': 'Indisponível',
  'common.unknown': 'Desconhecido',
  'common.notConfigured': 'Não configurado',
  'common.checking': 'Verificando',
  'common.expandDetails': 'Detalhes técnicos',
  'common.hideDetails': 'Ocultar detalhes técnicos',
  'common.errorCode': 'Código',
  'common.traceId': 'Identificador de rastreamento',
  'common.timestamp': 'Horário',
  'common.nextAction': 'Ação recomendada',
  'common.exportMarkdown': 'Exportar Markdown',
  'common.exportJson': 'Exportar JSON',
  'common.copySummary': 'Copiar resumo sanitizado',
  'common.openGuide': 'Abrir guia',

  // Shell e estrutura
  'shell.brandSubtitle': 'console local',
  'shell.currentProject': 'Projeto Atual',
  'shell.mainNav': 'Navegação principal',
  'shell.openNav': 'Abrir menu de navegação',
  'shell.closeNav': 'Fechar menu de navegação',
  'shell.skipToMain': 'Ir para o conteúdo principal',
  'shell.cliFirstFooter': 'CLI-first · Somente local',
  'shell.collapseSidebar': 'Recolher barra lateral',
  'shell.expandSidebar': 'Expandir barra lateral',
  'shell.commandPaletteTrigger': 'Pesquisar ou ir para…',
  'shell.commandPaletteAria': 'Abrir Paleta de Comandos (Ctrl+K)',
  'shell.notificationsAria': 'Abrir notificações da sessão',
  'shell.diagnosticsAria': 'Abrir central de diagnóstico',
  'shell.onboardingAria': 'Abrir assistente de primeiro uso',
  'shell.themeAria': 'Alternar tema ({current})',
  'shell.languageAria': 'Alternar idioma ({current})',
  'shell.endSession': 'Encerrar sessão',
  'shell.endSessionTitle': 'Encerrar sessão local da GUI?',
  'shell.endSessionDesc':
    'Esta ação limpa o cookie local de sessão (DELETE /api/v1/session). Será necessário executar `docgen ui` novamente no terminal para abrir uma nova sessão autenticada.',
  'shell.endSessionConfirm': 'Encerrar Sessão',
  'shell.sessionExchanging': 'Estabelecendo sessão local do DocGen…',
  'shell.sessionRejectedTitle': 'Código de lançamento rejeitado ou expirado',
  'shell.sessionRejectedDesc':
    'Não foi possível estabelecer uma sessão local do DocGen com o código informado.',
  'shell.sessionEndedTitle': 'Sessão local encerrada',
  'shell.sessionEndedDesc':
    'Você encerrou esta sessão local da GUI. Execute `docgen ui` no terminal quando quiser abrir uma nova sessão.',
  'shell.backendPrefix': 'Backend:',
  'shell.backendSessionClosed': 'sessão encerrada',
  'shell.backendUnavailable': 'indisponível',
  'shell.backendDemo': 'dados de demonstração',
  'shell.backendChecking': 'verificando',
  'shell.sseConnected': 'SSE: conectado',
  'shell.sseConnecting': 'SSE: conectando',
  'shell.sseReconnecting': 'SSE: reconectando (#{attempt})',
  'shell.sseDemoStatic': 'SSE: demonstração estática',
  'shell.sseUnavailable': 'SSE: indisponível',
  'shell.sseDisconnected': 'SSE: desconectado',
  'shell.sseIdle': 'SSE: ocioso',
  'shell.offlineBanner':
    'Navegador sem conexão de rede. As solicitações locais serão retomadas quando a conectividade voltar.',
  'shell.demoBannerTitle': 'Modo Demonstração',
  'shell.demoBannerBody':
    'Exibindo fixtures de desenvolvimento enquanto endpoints de docs/api/openapi.yaml estão pendentes. A atividade em tempo real dos agentes não é simulada.',

  // Preferências
  'theme.label': 'Tema',
  'theme.dark': 'Escuro',
  'theme.light': 'Claro',
  'theme.system': 'Sistema',
  'locale.label': 'Idioma',
  'locale.pt-BR': 'Português (BR)',
  'locale.en-US': 'English (US)',
  'density.label': 'Densidade visual',
  'density.comfortable': 'Confortável',
  'density.compact': 'Compacta',

  // Rótulos amigáveis dos 11 estados oficiais de tarefa (valores da API preservados)
  'taskState.CREATED': 'Criada',
  'taskState.ANALYZING': 'Analisando',
  'taskState.PLANNING': 'Planejando',
  'taskState.WAITING_APPROVAL': 'Aguardando Aprovação',
  'taskState.APPROVED': 'Aprovada',
  'taskState.EXECUTING': 'Executando',
  'taskState.VALIDATING': 'Validando',
  'taskState.REVIEWING': 'Em Revisão',
  'taskState.COMPLETED': 'Concluída',
  'taskState.FAILED': 'Falhou',
  'taskState.CANCELLED': 'Cancelada',

  // Rótulos amigáveis dos estados de execução
  'executionStatus.PENDING': 'Pendente',
  'executionStatus.RUNNING': 'Em execução',
  'executionStatus.COMPLETED': 'Concluída',
  'executionStatus.FAILED': 'Falhou',
  'executionStatus.CANCELLED': 'Cancelada',

  // Estados de erro e recuperação
  'errors.unableToLoad': 'Não foi possível carregar os dados',
  'errors.unexpected': 'Ocorreu um erro inesperado ao comunicar com o backend local.',
  'errors.sessionRequiredTitle': 'Sessão local necessária',
  'errors.sessionRequiredBody':
    'O cookie de sessão local do DocGen está ausente, expirado ou foi encerrado. Abra novamente a interface pelo terminal para gerar um novo código de lançamento de uso único.',
  'errors.sessionCookieNote':
    'Códigos de lançamento são de uso único e expiram em 60 segundos. A sessão usa exclusivamente cookies HttpOnly, sem gravar tokens no armazenamento do navegador.',
  'errors.checkSession': 'Verificar Sessão',
  'errors.backendUnavailableTitle': 'Backend local do DocGen indisponível',
  'errors.backendUnavailableBody':
    'A interface Web não conseguiu conectar ao servidor local da API do DocGen. Inicie o backend local e tente novamente.',
  'errors.backendUnavailableNote':
    'A interface nunca simula estado do backend em modo real. Você pode continuar operando o DocGen pela CLI enquanto a API local estiver fora do ar.',
  'errors.permissionDeniedTitle': 'Operação não permitida',
  'errors.permissionDeniedBody':
    'O backend do DocGen recusou esta ação conforme as políticas locais de segurança do workspace.',
  'errors.hint.APPROVAL_OUTDATED':
    'O plano ou conjunto de alterações foi atualizado após a abertura. Revise a versão mais recente antes de aprovar.',
  'errors.hint.INVALID_STATE':
    'Este recurso mudou de estado fora desta tela (por exemplo, via CLI). Recarregue para consultar o estado atual.',
  'errors.hint.RESUME_CONFLICT':
    'Arquivos do repositório mudaram após a interrupção. Restaure os arquivos modificados, replaneje ou cancele esta tarefa.',
  'errors.hint.TASK_ACTIVE':
    'Este projeto ainda possui uma tarefa ativa. Cancele ou aguarde o término antes de remover o cadastro.',
  'errors.hint.MODEL_NOT_CHOSEN':
    'Nenhum modelo padrão está configurado e nenhum modelo foi informado. Informe o nome de um modelo local e tente novamente.',
  'errors.hint.REPOSITORY_UNAVAILABLE':
    'O diretório do repositório está inacessível no disco. Verifique o caminho local e tente novamente.',
  'errors.hint.NOTE_EXISTS':
    'Já existe uma nota com a mesma categoria, projeto e título. Abra a nota existente para editá-la.',
  'errors.hint.NOTE_CONFLICT':
    'O conteúdo da nota foi alterado fora deste editor (por exemplo, no Obsidian ou na CLI). Recarregue a versão mais recente antes de salvar.',
  'errors.hint.NOTE_READ_ONLY':
    'Esta nota está em uma pasta não gerenciada do Obsidian fora de DocGen/. Edite diretamente no Obsidian.',
  'errors.hint.VAULT_NOT_CONNECTED':
    'Nenhum vault do Obsidian está conectado no momento. Conecte um vault antes de sincronizar.',
  'errors.hint.VAULT_UNAVAILABLE':
    'O vault do Obsidian conectado está inacessível no momento. A busca continua usando o último índice até o vault voltar.',
  'errors.hint.DEPENDENCY_UNAVAILABLE':
    'Uma dependência local (engine ou Ollama) está indisponível. Verifique Diagnóstico ou Modelos.',
  'errors.hint.RATE_LIMITED':
    'Muitas requisições enviadas ao servidor local. Aguarde brevemente antes de tentar novamente.',
  'errors.hint.WRITE_NOT_ALLOWED':
    'A escrita no repositório está desabilitada por padrão neste projeto. Habilite apenas quando estiver pronto para aplicar alterações aprovadas.',

  // Assistente de primeiro uso (Pacote 04)
  'onboarding.title': 'Boas-vindas ao DocGen',
  'onboarding.subtitle': 'Configuração guiada de primeiro uso do seu workspace local de engenharia',
  'onboarding.stepCounter': 'Etapa {current} de {total}',
  'onboarding.step1.title': 'Boas-vindas',
  'onboarding.step1.heading': 'Engenharia de software local com controle humano explícito',
  'onboarding.step1.body':
    'O DocGen executa localmente na sua máquina para inspecionar repositórios, mapear arquitetura, pesquisar código, manter memória persistente e coordenar planos e alterações supervisionadas por IA.',
  'onboarding.step1.localPoint':
    'Processamento local: o Backend Java mantém o estado autoritativo, memória H2 e redação do File Guardian.',
  'onboarding.step1.approvalPoint':
    'Aprovações humanas: todo plano, alteração de arquivo, exclusão, comando ou correção exige sua decisão explícita.',
  'onboarding.step1.noAiPoint':
    'Funciona sem IA: cadastro de projetos, inspeção de arquivos, mapa determinístico de arquitetura, busca de trechos e memória H2/Obsidian funcionam mesmo com o Ollama desligado.',
  'onboarding.step2.title': 'Ambiente',
  'onboarding.step2.heading': 'Verificação real pelos endpoints locais do DocGen',
  'onboarding.step2.desc':
    'Consultando GET /api/v1/system/status e GET /api/v1/system/version sem inventar hardware ou modelos.',
  'onboarding.step2.backend': 'API do Backend Local',
  'onboarding.step2.database': 'Banco Operacional (H2)',
  'onboarding.step2.engine': 'Engine Python / Runtime de IA',
  'onboarding.step2.provider': 'Provedor Local de IA',
  'onboarding.step2.memory': 'Memória Persistente',
  'onboarding.step2.version': 'Versão do Produto e Contrato',
  'onboarding.step3.title': 'Primeiro Projeto',
  'onboarding.step3.heading': 'Cadastre ou selecione seu primeiro repositório local',
  'onboarding.step3.desc':
    'Navegadores não podem escolher caminhos arbitrários do sistema nativamente. Informe abaixo o caminho local absoluto do repositório — a escrita permanece desabilitada por padrão até sua autorização.',
  'onboarding.step3.existingTitle': 'Projetos já cadastrados ({count})',
  'onboarding.step3.selectExisting': 'Definir como projeto ativo',
  'onboarding.step3.registerAnother': 'Cadastrar repositório local',
  'onboarding.step3.pathExamples':
    'Exemplos de caminho — Windows: C:\\Users\\bruno\\projetos\\meu-repo · Linux: /home/bruno/projetos/meu-repo · macOS: /Users/bruno/projetos/meu-repo',
  'onboarding.step4.title': 'Explorar Projeto',
  'onboarding.step4.heading': 'O que você já pode usar imediatamente',
  'onboarding.step4.desc':
    'Use estes atalhos para inspecionar seu repositório em modo somente leitura antes de criar qualquer tarefa com IA.',
  'onboarding.step4.inspect': 'Inspeção de Arquivos (File Guardian)',
  'onboarding.step4.inspectDesc': 'Veja exatamente quais arquivos entram no contexto, são excluídos ou redigidos.',
  'onboarding.step4.architecture': 'Mapa Determinístico de Arquitetura',
  'onboarding.step4.architectureDesc': 'Explore módulos, dependências, linguagens e pontos de entrada.',
  'onboarding.step4.snippets': 'Busca de Código (BM25)',
  'onboarding.step4.snippetsDesc': 'Pesquise trechos indexados com segurança sem acesso direto do navegador ao disco.',
  'onboarding.step4.memory': 'Memória Persistente (H2 + Obsidian opcional)',
  'onboarding.step4.memoryDesc': 'Registre decisões arquiteturais e notas técnicas localmente.',
  'onboarding.step5.title': 'IA Local (Ollama)',
  'onboarding.step5.heading': 'Situação do provedor de IA e recursos independentes',
  'onboarding.step5.desc':
    'A interface nunca acessa o Ollama diretamente. Toda inferência passa pelo Backend Java e pela Engine Python localmente.',
  'onboarding.step5.available':
    'O provedor de IA foi reportado como disponível pelo Backend. Você já pode criar tarefas, solicitar planos e executar análises arquiteturais por IA.',
  'onboarding.step5.unavailable':
    'O provedor de IA está indisponível ou não configurado no momento. Inicie o Ollama localmente (por exemplo `ollama serve`) com um modelo baixado e clique em Verificar novamente. Você pode avançar usando todos os recursos sem IA.',
  'onboarding.step5.needsAiList':
    'Exigem modelo local: planejamento de tarefas, alterações supervisionadas, análise arquitetural por IA e revisões pelo Reviewer.',
  'onboarding.step5.noAiList':
    'Funcionam sem modelo: Projetos, inspeção do File Guardian, arquitetura e dependências determinísticas, busca de código, memória H2, sync Obsidian e diagnóstico.',
  'onboarding.step6.title': 'Conclusão',
  'onboarding.step6.heading': 'Workspace pronto para uso',
  'onboarding.step6.desc':
    'Você pode reabrir este assistente a qualquer momento em Configurações, Documentação e Ajuda ou pela Paleta de Comandos (Ctrl+K).',
  'onboarding.step6.openDashboard': 'Ir para Visão Geral',
  'onboarding.step6.openDocs': 'Abrir Guias e Ajuda',
  'onboarding.step6.openDiagnostics': 'Abrir Diagnóstico',
  'onboarding.bannerTitle': 'Primeiro acesso ao DocGen?',
  'onboarding.bannerDesc':
    'Nenhum projeto cadastrado ainda. Abra o assistente guiado para verificar seu ambiente e cadastrar seu primeiro repositório local com segurança.',
  'onboarding.bannerAction': 'Iniciar Assistente',

  // Central de Diagnóstico (Pacote 06)
  'diagnostics.title': 'Central de Diagnóstico',
  'diagnostics.subtitle':
    'Verificação real dos componentes locais do DocGen usando os endpoints públicos do contrato OpenAPI 0.7.0-draft.',
  'diagnostics.recheck': 'Verificar novamente',
  'diagnostics.privacyNotice':
    'Relatório local sanitizado: a exportação omite tokens, cookies, credenciais, caminhos privados completos, código-fonte, prompts, diffs, logs e conteúdo de memórias. Nada é enviado a serviços externos.',
  'diagnostics.componentsTitle': 'Componentes Monitorados',
  'diagnostics.componentsSubtitle':
    'Informações ausentes são exibidas como Desconhecido — nunca assumidas como saudáveis',
  'diagnostics.recoveryTitle': 'Problemas Detectados e Orientação de Recuperação',
  'diagnostics.allHealthy': 'Todos os componentes reportados estão saudáveis na verificação atual.',
  'diagnostics.reportTitle': 'Relatório Sanitizado de Diagnóstico',
  'diagnostics.reportSubtitle': 'Exportação explícita acionada pelo usuário (download local ou cópia)',
  'diagnostics.contractNote':
    'Não presumimos um endpoint dedicado `docgen doctor` antes da publicação no OpenAPI; esta central usa exclusivamente GET /api/v1/system/status, GET /api/v1/system/version, GET /api/v1/memory e o estado do SSE.',

  // Central de Aprovações (Pacote 09)
  'approvals.title': 'Central de Aprovações Humanas',
  'approvals.subtitle':
    'Fila centralizada das decisões que dependem da sua revisão explícita em tarefas e propostas de memória.',
  'approvals.guarantee':
    'Toda aprovação é individual e explícita. Aprovação em lote, aprovação silenciosa e aprovação acidental por atalho de teclado são desabilitadas por design.',
  'approvals.scopeNotice':
    'Derivado dos endpoints públicos GET /api/v1/tasks (status=WAITING_APPROVAL) e GET /api/v1/memory/notes (state=PROPOSED). As contagens refletem os itens carregados nos limites da API.',
  'approvals.tasksTab': 'Decisões em Tarefas',
  'approvals.memoryTab': 'Propostas de Memória',
  'approvals.emptyTasks': 'Nenhuma tarefa aguardando sua aprovação no momento.',
  'approvals.emptyMemory': 'Nenhuma proposta de memória pendente de revisão.',
  'approvals.reviewAndDecide': 'Revisar e Decidir',
  'approvals.openMemoryProposal': 'Inspecionar na Memória',

  // Visualizador de Diffs (Pacote 10)
  'diff.unified': 'Unificado',
  'diff.sideBySide': 'Lado a lado',
  'diff.expandAll': 'Expandir tudo',
  'diff.collapseAll': 'Recolher tudo',
  'diff.collapse': 'Recolher',
  'diff.expand': 'Expandir',
  'diff.oldLine': 'Ant.',
  'diff.newLine': 'Nov.',
  'diff.truncatedNotice':
    'O conteúdo do diff pode estar truncado pelos limites do backend — verifique com atenção.',
  'diff.emptyFile':
    'Nenhuma linha textual de diff retornada para este arquivo vazio (0 linhas adicionadas, 0 removidas).',
  'diff.untrustedNotice':
    'Renderizado estritamente como texto não confiável (D-13) — nunca gravado no navegador ou em logs.',
  'diff.jumpToFile': 'Arquivos nesta alteração',
  'diff.linesCount': '{count} linha(s)',

  // Paleta de Comandos (Pacote 18)
  'palette.placeholder': 'Digite uma página, projeto, tarefa ou ação…',
  'palette.ariaLabel': 'Paleta de Comandos',
  'palette.empty': 'Nenhum comando, página, projeto ou tarefa correspondente.',
  'palette.group.navigation': 'Navegação',
  'palette.group.projects': 'Projetos',
  'palette.group.tasks': 'Tarefas',
  'palette.group.actions': 'Ações do Workspace',
  'palette.action.toggleTheme': 'Alternar tema (Escuro / Claro / Sistema)',
  'palette.action.toggleLocale': 'Alternar idioma (Português / English)',
  'palette.action.newProject': 'Cadastrar novo projeto local',
  'palette.action.newTask': 'Criar nova tarefa de engenharia',
  'palette.action.openOnboarding': 'Abrir Assistente de Primeiro Uso',
  'palette.action.openDiagnostics': 'Abrir Central de Diagnóstico',
  'palette.action.openApprovals': 'Abrir Central de Aprovações',
  'palette.action.openHelp': 'Abrir Documentação e Central de Ajuda',
  'palette.footerHint':
    '↑↓ Navegar · Enter Abrir · Esc Fechar · Segurança: aprovações e exclusões exigem confirmação explícita',

  // Central de Notificações (Pacote 19)
  'notifications.title': 'Atividade e Notificações da Sessão',
  'notifications.sessionOnlyNote':
    'Local apenas a esta sessão do navegador. Marcar como lida ou limpar nunca altera nem resolve operações no backend.',
  'notifications.markAllRead': 'Marcar todas como lidas',
  'notifications.clearAll': 'Limpar lista local',
  'notifications.empty':
    'Nenhuma notificação nesta sessão ainda. Eventos SSE e aprovações pendentes aparecerão aqui.',
  'notifications.openItem': 'Abrir',

  // Dashboard (Pacote 05)
  'overview.title': 'Visão Geral',
  'overview.quickActions': 'Ações Rápidas',
  'overview.continueWorking': 'Continuar Trabalhando',
  'overview.scopePageNote':
    'As contagens refletem os registros retornados no snapshot atual do workspace.',
  'overview.addProject': 'Cadastrar Projeto',
  'overview.newTask': 'Nova Tarefa',
  'overview.viewApprovals': 'Revisar Aprovações',
  'overview.exploreArch': 'Explorar Arquitetura',
  'overview.searchCode': 'Pesquisar Código',
  'overview.openMemory': 'Abrir Memória',
  'overview.runDiagnostics': 'Executar Diagnóstico',

  // Projetos (Pacote 07)
  'projects.sortLabel': 'Ordenar por',
  'projects.sortName': 'Nome (A–Z)',
  'projects.sortUpdated': 'Atualização recente',
  'projects.sortStatus': 'Disponibilidade',
  'projects.viewTable': 'Lista',
  'projects.viewCards': 'Cards',
  'projects.pinned': 'Fixados',
  'projects.pin': 'Fixar projeto',
  'projects.unpin': 'Desafixar projeto',
  'projects.filterAll': 'Todos os estados',
  'projects.filterAvailable': 'Somente disponíveis',
  'projects.filterIssues': 'Indisponíveis / Com falha',

  // Tarefas (Pacote 08)
  'tasks.quickTemplates': 'Sugestões editáveis de pedido (nunca executadas automaticamente)',
  'tasks.timelineTitle': 'Linha do Tempo Cronológica',
  'tasks.timelineSubtitle': 'Apenas timestamps e sequências oficialmente registrados',
  'tasks.filterNeedsApproval': 'Aguardando aprovação',
  'tasks.filterFailed': 'Falhas / Interrompidas',

  // Execuções (Pacote 11)
  'executions.autoScroll': 'Rolagem automática',
  'executions.lineWrap': 'Quebrar linhas',
  'executions.jumpToBottom': 'Ir para o final',
  'executions.staleWarning':
    'As atualizações SSE estão interrompidas no momento. O estado e os logs exibidos podem estar desatualizados até a reconexão ou recarga manual.',

  // Agentes (Pacote 12)
  'agents.deterministicBadge': 'Determinístico (Java)',
  'agents.inferenceBadge': 'Inferência LLM',
  'agents.approvalBadge': 'Exige Aprovação Humana',
  'agents.lifecycleTitle': 'Fluxo Supervisionado do DocGen (Explicativo)',
  'agents.lifecycleSubtitle':
    'Visão explicativa do ciclo de vida — não corresponde ao histórico de uma tarefa específica.',

  // Arquitetura (Pacote 14)
  'architecture.deterministicBadge': 'Mapa Determinístico (File Guardian)',
  'architecture.aiBadge': 'Análise Arquitetural por IA',
  'architecture.graphTitle': 'Diagrama Interativo de Dependências entre Módulos',
  'architecture.graphSubtitle': 'Derivado estritamente das arestas verificadas pelo Backend',
  'architecture.graphReset': 'Mostrar todas as arestas',

  // Documentação e Ajuda (Pacote 16)
  'docs.tabHelp': 'Guias e Ajuda do DocGen',
  'docs.tabProject': 'Documentação do Projeto',
  'docs.futureNoticeTitle': 'Endpoint de documentação de projetos previsto para a fase B8',
  'docs.futureNoticeBody':
    'O servidor OpenAPI 0.7.0-draft conectado ainda não expõe GET /api/v1/documents. Utilize a aba Guias e Ajuda do DocGen imediatamente ou consulte arquivos do repositório em Arquitetura e Busca de Código.',

  // Modelos e Configurações (Pacote 17)
  'models.b8NoticeTitle': 'Gerenciamento detalhado de modelos previsto para a fase B8.3',
  'models.b8NoticeBody':
    'O servidor OpenAPI 0.7.0-draft conectado informa o estado do provedor via GET /api/v1/system/status, enquanto GET /api/v1/models/providers será entregue na B8.3. Abaixo está o resumo real informado pelo Backend, sem consultar o Ollama diretamente.',
  'settings.localSectionTitle': 'Preferências Locais da Interface',
  'settings.localSectionSubtitle':
    'Salvas localmente neste navegador (apenas preferências visuais — zero segredos, caminhos ou configuração do backend).',
  'settings.backendSectionTitle': 'Configurações do Produto (Backend)',
  'settings.backendSectionSubtitle':
    'Configuração autoritativa do DocGen mantida pelo Backend Java (B8.3).',
  'settings.backendPendingTitle': 'Endpoint de configurações do backend previsto para a fase B8.3',
  'settings.backendPendingBody':
    'GET /api/v1/settings ainda não está publicado na OpenAPI 0.7.0-draft. As preferências locais acima já têm efeito imediato; configurações do produto (modelo padrão, provedor, diretório de dados, comandos autorizados) seguem gerenciadas pela CLI.',
  'settings.resetLocal': 'Restaurar Preferências Locais',
  'settings.resetLocalDone': 'Preferências locais da interface restauradas para o padrão.',
  'settings.reopenOnboarding': 'Reabrir Assistente de Primeiro Uso',
  'settings.logAutoScroll': 'Rolagem automática nos logs de execução',
  'settings.logLineWrap': 'Quebra de linha em logs extensos',
  'settings.sidebarCollapsed': 'Iniciar com barra lateral compacta no desktop',
};
