import * as Dialog from '@radix-ui/react-dialog';
import {
  ArrowLeft,
  ArrowRight,
  BookOpen,
  Boxes,
  CheckCircle2,
  Cpu,
  Database,
  FileSearch,
  FolderKanban,
  FolderPlus,
  RefreshCw,
  Search,
  ShieldCheck,
  Sparkles,
  Stethoscope,
  X,
} from 'lucide-react';
import { useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useWorkspace } from '@/app/providers/AppProviders';
import { Alert } from '@/components/ui/Alert';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { buildDiagnosticSnapshot } from '@/features/diagnostics/diagnosticReport';
import { RegisterProjectDialog } from '@/features/projects/RegisterProjectDialog';
import { useMemoryOverview } from '@/hooks/useMemory';
import { useOverview } from '@/hooks/useOverview';
import { useProjects } from '@/hooks/useProjects';
import { useUiPreferences } from '@/preferences/useUiPreferences';

const TOTAL_STEPS = 6;

export interface FirstRunWizardProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
}

export function FirstRunWizard({ open, onOpenChange }: FirstRunWizardProps) {
  const navigate = useNavigate();
  const {
    activeProjectId,
    dataMode,
    isOnline,
    sessionStatus,
    setActiveProjectId,
    sseState,
  } = useWorkspace();
  const {
    locale,
    markOnboardingCompleted,
    recordRecentProject,
    resolvedTheme,
    t,
  } = useUiPreferences();

  const [step, setStep] = useState(1);
  const [registerOpen, setRegisterOpen] = useState(false);

  const overviewQuery = useOverview();
  const projectsQuery = useProjects();
  const memoryQuery = useMemoryOverview();

  const projects = useMemo(
    () => projectsQuery.data?.data ?? overviewQuery.data?.data.projects ?? [],
    [projectsQuery.data, overviewQuery.data],
  );
  const targetProject = useMemo(
    () => projects.find((p) => p.id === activeProjectId) ?? projects[0] ?? null,
    [projects, activeProjectId],
  );

  const diagnosticSnapshot = useMemo(
    () =>
      buildDiagnosticSnapshot({
        health: overviewQuery.data?.data.health,
        healthError: overviewQuery.isError ? overviewQuery.error : undefined,
        memoryOverview: memoryQuery.data?.data,
        dataMode,
        locale,
        theme: resolvedTheme,
        sessionStatus,
        sseState,
        browserOnline: isOnline,
      }),
    [
      overviewQuery.data,
      overviewQuery.isError,
      overviewQuery.error,
      memoryQuery.data,
      dataMode,
      locale,
      resolvedTheme,
      sessionStatus,
      sseState,
      isOnline,
    ],
  );

  const providerCheck = diagnosticSnapshot.components.find((c) => c.id === 'provider');
  const providerAvailable = providerCheck?.status === 'AVAILABLE';

  const stepTitles = [
    t('onboarding.step1.title'),
    t('onboarding.step2.title'),
    t('onboarding.step3.title'),
    t('onboarding.step4.title'),
    t('onboarding.step5.title'),
    t('onboarding.step6.title'),
  ];

  function handleCompleteAndClose(targetPath?: string) {
    markOnboardingCompleted();
    setStep(1);
    onOpenChange(false);
    if (targetPath) {
      navigate(targetPath);
    }
  }

  function handleSkip() {
    markOnboardingCompleted();
    setStep(1);
    onOpenChange(false);
  }

  function handleSelectProject(projectId: string) {
    setActiveProjectId(projectId);
    recordRecentProject(projectId);
  }

  function handleRecheck() {
    void overviewQuery.refetch();
    void memoryQuery.refetch();
    void projectsQuery.refetch();
  }

  return (
    <>
      <Dialog.Root
        open={open}
        onOpenChange={(nextOpen) => {
          if (!nextOpen) {
            setStep(1);
          }
          onOpenChange(nextOpen);
        }}
      >
        <Dialog.Portal>
          <Dialog.Overlay className="fixed inset-0 z-40 bg-[var(--dg-backdrop)]" />
          <Dialog.Content
            aria-describedby="onboarding-wizard-subtitle"
            className="fixed left-1/2 top-1/2 z-50 flex max-h-[90vh] w-[calc(100vw-2rem)] max-w-2xl -translate-x-1/2 -translate-y-1/2 flex-col overflow-hidden rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] shadow-[var(--dg-shadow-overlay)]"
          >
            {/* Header */}
            <div className="flex items-start justify-between gap-3 border-b border-[var(--dg-border-subtle)] px-5 py-4">
              <div className="flex items-start gap-2.5">
                <Sparkles
                  aria-hidden="true"
                  className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-accent)]"
                />
                <div>
                  <Dialog.Title className="text-[15px] font-semibold text-[var(--dg-text-primary)]">
                    {t('onboarding.title')}
                  </Dialog.Title>
                  <Dialog.Description
                    id="onboarding-wizard-subtitle"
                    className="mt-0.5 text-[12px] text-[var(--dg-text-secondary)]"
                  >
                    {t('onboarding.subtitle')}
                  </Dialog.Description>
                </div>
              </div>
              <Dialog.Close asChild>
                <button
                  type="button"
                  aria-label={t('common.close')}
                  className="rounded-[var(--dg-radius-sm)] p-1 text-[var(--dg-text-muted)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]"
                >
                  <X className="h-4 w-4" />
                </button>
              </Dialog.Close>
            </div>

            {/* Step progress strip */}
            <div className="border-b border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-5 py-2.5">
              <div className="flex items-center justify-between gap-2 text-[11px] text-[var(--dg-text-muted)]">
                <span className="font-mono font-semibold text-[var(--dg-text-primary)]">
                  {t('onboarding.stepCounter', { current: step, total: TOTAL_STEPS })}
                </span>
                <span>{stepTitles[step - 1]}</span>
              </div>
              <ol className="mt-2 grid grid-cols-6 gap-1.5" aria-label={t('onboarding.subtitle')}>
                {stepTitles.map((title, index) => {
                  const number = index + 1;
                  const active = number === step;
                  const done = number < step;
                  return (
                    <li key={title}>
                      <button
                        type="button"
                        onClick={() => setStep(number)}
                        aria-current={active ? 'step' : undefined}
                        title={`${number}. ${title}`}
                        className={`h-1.5 w-full rounded-full transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)] ${
                          active
                            ? 'bg-[var(--dg-accent)]'
                            : done
                              ? 'bg-[var(--dg-success)]'
                              : 'bg-[var(--dg-border-default)]'
                        }`}
                      >
                        <span className="sr-only">
                          {number}. {title}
                        </span>
                      </button>
                    </li>
                  );
                })}
              </ol>
            </div>

            {/* Step content */}
            <div className="flex-1 overflow-y-auto px-5 py-4">
              {step === 1 && (
                <div className="space-y-3">
                  <h3 className="text-[14px] font-semibold text-[var(--dg-text-primary)]">
                    {t('onboarding.step1.heading')}
                  </h3>
                  <p className="text-[13px] leading-relaxed text-[var(--dg-text-secondary)]">
                    {t('onboarding.step1.body')}
                  </p>
                  <ul className="space-y-2 text-[12px] text-[var(--dg-text-primary)]">
                    <li className="flex items-start gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
                      <ShieldCheck
                        aria-hidden="true"
                        className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-accent)]"
                      />
                      <span>{t('onboarding.step1.localPoint')}</span>
                    </li>
                    <li className="flex items-start gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
                      <CheckCircle2
                        aria-hidden="true"
                        className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-success)]"
                      />
                      <span>{t('onboarding.step1.approvalPoint')}</span>
                    </li>
                    <li className="flex items-start gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
                      <Cpu
                        aria-hidden="true"
                        className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-info)]"
                      />
                      <span>{t('onboarding.step1.noAiPoint')}</span>
                    </li>
                  </ul>
                </div>
              )}

              {step === 2 && (
                <div className="space-y-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div>
                      <h3 className="text-[14px] font-semibold text-[var(--dg-text-primary)]">
                        {t('onboarding.step2.heading')}
                      </h3>
                      <p className="mt-0.5 text-[12px] text-[var(--dg-text-secondary)]">
                        {t('onboarding.step2.desc')}
                      </p>
                    </div>
                    <Button
                      size="sm"
                      variant="secondary"
                      onClick={handleRecheck}
                      disabled={overviewQuery.isFetching}
                    >
                      <RefreshCw
                        aria-hidden="true"
                        className={`h-3.5 w-3.5 ${overviewQuery.isFetching ? 'animate-spin' : ''}`}
                      />
                      {t('diagnostics.recheck')}
                    </Button>
                  </div>
                  <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                    {diagnosticSnapshot.components
                      .filter((c) =>
                        ['backend', 'database', 'engine', 'provider', 'obsidian', 'version'].includes(
                          c.id,
                        ),
                      )
                      .map((check) => (
                        <div
                          key={check.id}
                          className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3"
                        >
                          <div className="flex items-center justify-between gap-2">
                            <span className="text-[12px] font-semibold text-[var(--dg-text-primary)]">
                              {check.name}
                            </span>
                            <Badge
                              tone={
                                check.status === 'AVAILABLE'
                                  ? 'success'
                                  : check.status === 'DEGRADED'
                                    ? 'warning'
                                    : check.status === 'UNAVAILABLE'
                                      ? 'danger'
                                      : check.status === 'NOT_CONFIGURED'
                                        ? 'info'
                                        : 'neutral'
                              }
                            >
                              {check.status === 'AVAILABLE'
                                ? t('common.available')
                                : check.status === 'DEGRADED'
                                  ? t('common.degraded')
                                  : check.status === 'UNAVAILABLE'
                                    ? t('common.unavailable')
                                    : check.status === 'NOT_CONFIGURED'
                                      ? t('common.notConfigured')
                                      : t('common.unknown')}
                            </Badge>
                          </div>
                          <p className="mt-1 text-[11px] text-[var(--dg-text-secondary)]">
                            {check.detail}
                          </p>
                        </div>
                      ))}
                  </div>
                </div>
              )}

              {step === 3 && (
                <div className="space-y-3">
                  <h3 className="text-[14px] font-semibold text-[var(--dg-text-primary)]">
                    {t('onboarding.step3.heading')}
                  </h3>
                  <p className="text-[12px] leading-relaxed text-[var(--dg-text-secondary)]">
                    {t('onboarding.step3.desc')}
                  </p>
                  <p className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] px-3 py-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
                    {t('onboarding.step3.pathExamples')}
                  </p>
                  {projects.length > 0 && (
                    <div className="space-y-2">
                      <p className="text-[12px] font-medium text-[var(--dg-text-primary)]">
                        {t('onboarding.step3.existingTitle', { count: projects.length })}
                      </p>
                      <div className="max-h-40 space-y-1.5 overflow-y-auto">
                        {projects.map((project) => {
                          const selected = targetProject?.id === project.id;
                          return (
                            <div
                              key={project.id}
                              className={`flex items-center justify-between gap-2 rounded-[var(--dg-radius-md)] border px-3 py-2 ${
                                selected
                                  ? 'border-[var(--dg-accent)] bg-[var(--dg-accent-muted)]'
                                  : 'border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)]'
                              }`}
                            >
                              <div className="min-w-0">
                                <p className="truncate text-[12px] font-semibold text-[var(--dg-text-primary)]">
                                  {project.name}
                                </p>
                                <p className="truncate font-mono text-[11px] text-[var(--dg-text-muted)]">
                                  {project.repositoryPath}
                                </p>
                              </div>
                              <Button
                                size="sm"
                                variant={selected ? 'primary' : 'secondary'}
                                onClick={() => handleSelectProject(project.id)}
                              >
                                {t('onboarding.step3.selectExisting')}
                              </Button>
                            </div>
                          );
                        })}
                      </div>
                    </div>
                  )}
                  <div>
                    <Button size="sm" variant="primary" onClick={() => setRegisterOpen(true)}>
                      <FolderPlus aria-hidden="true" className="h-3.5 w-3.5" />
                      {t('onboarding.step3.registerAnother')}
                    </Button>
                  </div>
                </div>
              )}

              {step === 4 && (
                <div className="space-y-3">
                  <h3 className="text-[14px] font-semibold text-[var(--dg-text-primary)]">
                    {t('onboarding.step4.heading')}
                  </h3>
                  <p className="text-[12px] text-[var(--dg-text-secondary)]">
                    {t('onboarding.step4.desc')}
                  </p>
                  <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                    <button
                      type="button"
                      onClick={() =>
                        handleCompleteAndClose(
                          targetProject ? `/projects/${targetProject.id}` : '/projects',
                        )
                      }
                      className="flex flex-col items-start gap-1 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] p-3 text-left transition-colors hover:border-[var(--dg-accent)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]"
                    >
                      <div className="flex items-center gap-2 text-[12px] font-semibold text-[var(--dg-text-primary)]">
                        <FileSearch aria-hidden="true" className="h-4 w-4 text-[var(--dg-accent)]" />
                        <span>{t('onboarding.step4.inspect')}</span>
                      </div>
                      <p className="text-[11px] text-[var(--dg-text-secondary)]">
                        {t('onboarding.step4.inspectDesc')}
                      </p>
                    </button>

                    <button
                      type="button"
                      onClick={() => handleCompleteAndClose('/architecture')}
                      className="flex flex-col items-start gap-1 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] p-3 text-left transition-colors hover:border-[var(--dg-accent)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]"
                    >
                      <div className="flex items-center gap-2 text-[12px] font-semibold text-[var(--dg-text-primary)]">
                        <Boxes aria-hidden="true" className="h-4 w-4 text-[var(--dg-accent)]" />
                        <span>{t('onboarding.step4.architecture')}</span>
                      </div>
                      <p className="text-[11px] text-[var(--dg-text-secondary)]">
                        {t('onboarding.step4.architectureDesc')}
                      </p>
                    </button>

                    <button
                      type="button"
                      onClick={() =>
                        handleCompleteAndClose(
                          targetProject ? `/projects/${targetProject.id}` : '/projects',
                        )
                      }
                      className="flex flex-col items-start gap-1 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] p-3 text-left transition-colors hover:border-[var(--dg-accent)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]"
                    >
                      <div className="flex items-center gap-2 text-[12px] font-semibold text-[var(--dg-text-primary)]">
                        <Search aria-hidden="true" className="h-4 w-4 text-[var(--dg-accent)]" />
                        <span>{t('onboarding.step4.snippets')}</span>
                      </div>
                      <p className="text-[11px] text-[var(--dg-text-secondary)]">
                        {t('onboarding.step4.snippetsDesc')}
                      </p>
                    </button>

                    <button
                      type="button"
                      onClick={() => handleCompleteAndClose('/memory')}
                      className="flex flex-col items-start gap-1 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] p-3 text-left transition-colors hover:border-[var(--dg-accent)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]"
                    >
                      <div className="flex items-center gap-2 text-[12px] font-semibold text-[var(--dg-text-primary)]">
                        <Database aria-hidden="true" className="h-4 w-4 text-[var(--dg-accent)]" />
                        <span>{t('onboarding.step4.memory')}</span>
                      </div>
                      <p className="text-[11px] text-[var(--dg-text-secondary)]">
                        {t('onboarding.step4.memoryDesc')}
                      </p>
                    </button>
                  </div>
                </div>
              )}

              {step === 5 && (
                <div className="space-y-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <h3 className="text-[14px] font-semibold text-[var(--dg-text-primary)]">
                      {t('onboarding.step5.heading')}
                    </h3>
                    <Button
                      size="sm"
                      variant="secondary"
                      onClick={handleRecheck}
                      disabled={overviewQuery.isFetching}
                    >
                      <RefreshCw
                        aria-hidden="true"
                        className={`h-3.5 w-3.5 ${overviewQuery.isFetching ? 'animate-spin' : ''}`}
                      />
                      {t('diagnostics.recheck')}
                    </Button>
                  </div>
                  <p className="text-[12px] text-[var(--dg-text-secondary)]">
                    {t('onboarding.step5.desc')}
                  </p>
                  <Alert tone={providerAvailable ? 'success' : 'warning'}>
                    {providerAvailable
                      ? t('onboarding.step5.available')
                      : t('onboarding.step5.unavailable')}
                  </Alert>
                  <div className="space-y-2 text-[12px]">
                    <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[var(--dg-text-primary)]">
                      {t('onboarding.step5.noAiList')}
                    </div>
                    <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[var(--dg-text-secondary)]">
                      {t('onboarding.step5.needsAiList')}
                    </div>
                  </div>
                </div>
              )}

              {step === 6 && (
                <div className="space-y-3">
                  <h3 className="text-[14px] font-semibold text-[var(--dg-text-primary)]">
                    {t('onboarding.step6.heading')}
                  </h3>
                  <p className="text-[12px] text-[var(--dg-text-secondary)]">
                    {t('onboarding.step6.desc')}
                  </p>
                  <div className="flex flex-wrap gap-2">
                    <Button
                      size="sm"
                      variant="primary"
                      onClick={() => handleCompleteAndClose('/overview')}
                    >
                      <FolderKanban aria-hidden="true" className="h-3.5 w-3.5" />
                      {t('onboarding.step6.openDashboard')}
                    </Button>
                    <Button
                      size="sm"
                      variant="secondary"
                      onClick={() => handleCompleteAndClose('/documentation')}
                    >
                      <BookOpen aria-hidden="true" className="h-3.5 w-3.5" />
                      {t('onboarding.step6.openDocs')}
                    </Button>
                    <Button
                      size="sm"
                      variant="secondary"
                      onClick={() => handleCompleteAndClose('/diagnostics')}
                    >
                      <Stethoscope aria-hidden="true" className="h-3.5 w-3.5" />
                      {t('onboarding.step6.openDiagnostics')}
                    </Button>
                  </div>
                </div>
              )}
            </div>

            {/* Footer */}
            <div className="flex flex-wrap items-center justify-between gap-2 border-t border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-5 py-3">
              <Button size="sm" variant="ghost" onClick={handleSkip}>
                {t('common.skip')}
              </Button>
              <div className="flex items-center gap-2">
                {step > 1 && (
                  <Button size="sm" variant="secondary" onClick={() => setStep((s) => s - 1)}>
                    <ArrowLeft aria-hidden="true" className="h-3.5 w-3.5" />
                    {t('common.previous')}
                  </Button>
                )}
                {step < TOTAL_STEPS ? (
                  <Button size="sm" variant="primary" onClick={() => setStep((s) => s + 1)}>
                    {t('common.next')}
                    <ArrowRight aria-hidden="true" className="h-3.5 w-3.5" />
                  </Button>
                ) : (
                  <Button size="sm" variant="primary" onClick={() => handleCompleteAndClose()}>
                    <CheckCircle2 aria-hidden="true" className="h-3.5 w-3.5" />
                    {t('common.finish')}
                  </Button>
                )}
              </div>
            </div>
          </Dialog.Content>
        </Dialog.Portal>
      </Dialog.Root>

      <RegisterProjectDialog
        open={registerOpen}
        onOpenChange={setRegisterOpen}
        onRegistered={(project) => {
          setActiveProjectId(project.id);
          recordRecentProject(project.id);
          setStep(4);
        }}
      />
    </>
  );
}
