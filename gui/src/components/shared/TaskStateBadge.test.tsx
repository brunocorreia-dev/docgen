import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { TASK_STATUSES } from '@/types/domain';
import { TaskStateBadge } from './TaskStateBadge';

describe('TaskStateBadge', () => {
  it('renders all 11 official Backend task states verbatim', () => {
    expect(TASK_STATUSES).toHaveLength(11);

    render(
      <div>
        {TASK_STATUSES.map((status) => (
          <TaskStateBadge key={status} status={status} />
        ))}
      </div>,
    );

    for (const status of TASK_STATUSES) {
      expect(screen.getByText(status)).toBeInTheDocument();
    }
  });
});
