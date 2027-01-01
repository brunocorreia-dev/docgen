import * as Dialog from '@radix-ui/react-dialog';
import { Bell, CheckCheck, ExternalLink, Trash2, X } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { formatShortTimestamp } from '@/lib/format';
import { useUiPreferences } from '@/preferences/useUiPreferences';
import type { SessionNotification } from './notificationStore';

export interface NotificationCenterProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  notifications: SessionNotification[];
  onMarkRead: (id: string) => void;
  onMarkAllRead: () => void;
  onClearAll: () => void;
}

export function NotificationCenter({
  open,
  onOpenChange,
  notifications,
  onMarkRead,
  onMarkAllRead,
  onClearAll,
}: NotificationCenterProps) {
  const navigate = useNavigate();
  const { locale, t } = useUiPreferences();
  const unreadCount = notifications.filter((item) => !item.read).length;

  function handleOpenItem(item: SessionNotification) {
    onMarkRead(item.id);
    onOpenChange(false);
    navigate(item.targetPath);
  }

  return (
    <Dialog.Root open={open} onOpenChange={onOpenChange}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-40 bg-[var(--dg-backdrop)]" />
        <Dialog.Content
          aria-describedby="notifications-session-note"
          className="fixed right-4 top-[calc(var(--dg-topbar-height)+0.5rem)] z-50 flex max-h-[80vh] w-[calc(100vw-2rem)] max-w-md flex-col overflow-hidden rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] shadow-[var(--dg-shadow-overlay)]"
        >
          <div className="flex items-center justify-between gap-2 border-b border-[var(--dg-border-subtle)] px-4 py-3">
            <div className="flex items-center gap-2">
              <Bell aria-hidden="true" className="h-4 w-4 text-[var(--dg-accent)]" />
              <Dialog.Title className="text-[13px] font-semibold text-[var(--dg-text-primary)]">
                {t('notifications.title')}
              </Dialog.Title>
              {unreadCount > 0 && <Badge tone="warning">{unreadCount}</Badge>}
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

          <p
            id="notifications-session-note"
            className="border-b border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-4 py-2 text-[11px] text-[var(--dg-text-muted)]"
          >
            {t('notifications.sessionOnlyNote')}
          </p>

          <div className="flex items-center justify-between gap-2 border-b border-[var(--dg-border-subtle)] px-4 py-2">
            <Button
              size="sm"
              variant="ghost"
              disabled={unreadCount === 0}
              onClick={onMarkAllRead}
            >
              <CheckCheck aria-hidden="true" className="h-3.5 w-3.5" />
              {t('notifications.markAllRead')}
            </Button>
            <Button
              size="sm"
              variant="ghost"
              disabled={notifications.length === 0}
              onClick={onClearAll}
            >
              <Trash2 aria-hidden="true" className="h-3.5 w-3.5" />
              {t('notifications.clearAll')}
            </Button>
          </div>

          <div className="flex-1 overflow-y-auto p-3">
            {notifications.length === 0 ? (
              <p className="py-6 text-center text-[12px] text-[var(--dg-text-muted)]">
                {t('notifications.empty')}
              </p>
            ) : (
              <ul className="space-y-2">
                {notifications.map((item) => (
                  <li
                    key={item.id}
                    className={`rounded-[var(--dg-radius-md)] border p-2.5 transition-colors ${
                      item.read
                        ? 'border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] opacity-80'
                        : 'border-[var(--dg-accent-border)] bg-[var(--dg-bg-canvas)]'
                    }`}
                  >
                    <div className="flex items-start justify-between gap-2">
                      <div className="min-w-0 flex-1">
                        <div className="flex items-center gap-1.5">
                          <Badge
                            tone={
                              item.kind === 'approval'
                                ? 'warning'
                                : item.kind === 'system'
                                  ? 'info'
                                  : 'neutral'
                            }
                          >
                            {item.kind}
                          </Badge>
                          <span className="font-mono text-[10px] text-[var(--dg-text-muted)]">
                            {formatShortTimestamp(item.timestamp, locale)}
                          </span>
                        </div>
                        <p className="mt-1 text-[12px] font-semibold text-[var(--dg-text-primary)]">
                          {item.title}
                        </p>
                        <p className="mt-0.5 truncate text-[11px] text-[var(--dg-text-secondary)]">
                          {item.detail}
                        </p>
                      </div>
                      <Button
                        size="sm"
                        variant="secondary"
                        onClick={() => handleOpenItem(item)}
                      >
                        <ExternalLink aria-hidden="true" className="h-3 w-3" />
                        {t('notifications.openItem')}
                      </Button>
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
