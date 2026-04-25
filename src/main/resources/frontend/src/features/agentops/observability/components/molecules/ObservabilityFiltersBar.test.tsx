import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ObservabilityFiltersBar } from './ObservabilityFiltersBar';

describe('ObservabilityFiltersBar', () => {
  afterEach(cleanup);

  it('expands advanced filters and propagates field changes', async () => {
    const user = userEvent.setup();
    const onProjectIdChange = vi.fn();
    const onAgentGroupChange = vi.fn();
    const onModelChange = vi.fn();

    render(
      <ObservabilityFiltersBar
        periodPreset="last7d"
        customStartDate=""
        customEndDate=""
        compareMode="prevPeriod"
        granularity="day"
        periodLabel="16 апреля 2026 г. - 23 апреля 2026 г. (Пред. 7 дней)"
        projectId=""
        agentGroup=""
        model=""
        onPeriodPresetChange={vi.fn()}
        onCustomStartDateChange={vi.fn()}
        onCustomEndDateChange={vi.fn()}
        onCompareModeChange={vi.fn()}
        onGranularityChange={vi.fn()}
        onProjectIdChange={onProjectIdChange}
        onAgentGroupChange={onAgentGroupChange}
        onModelChange={onModelChange}
      />
    );

    expect(screen.queryByPlaceholderText(/UUID/i)).toBeNull();

    await user.click(screen.getByRole('button', { name: /фильтры/i }));

    const projectIdInput = screen.getByPlaceholderText(/UUID/i);
    const agentGroupInput = screen.getByPlaceholderText(/L4/i);
    const modelInput = screen.getByPlaceholderText(/gpt-4o/i);

    fireEvent.change(projectIdInput, { target: { value: 'project-1' } });
    fireEvent.change(agentGroupInput, { target: { value: 'L5' } });
    fireEvent.change(modelInput, { target: { value: 'gpt-4.1' } });

    expect(onProjectIdChange).toHaveBeenLastCalledWith('project-1');
    expect(onAgentGroupChange).toHaveBeenLastCalledWith('L5');
    expect(onModelChange).toHaveBeenLastCalledWith('gpt-4.1');
  });

  it('shows and updates custom period dates', () => {
    const onCustomStartDateChange = vi.fn();
    const onCustomEndDateChange = vi.fn();

    render(
      <ObservabilityFiltersBar
        periodPreset="custom"
        customStartDate="2026-04-01"
        customEndDate="2026-04-23"
        compareMode="prevPeriod"
        granularity="day"
        periodLabel="1 апреля 2026 г. - 23 апреля 2026 г. (Пред. период)"
        projectId=""
        agentGroup=""
        model=""
        onPeriodPresetChange={vi.fn()}
        onCustomStartDateChange={onCustomStartDateChange}
        onCustomEndDateChange={onCustomEndDateChange}
        onCompareModeChange={vi.fn()}
        onGranularityChange={vi.fn()}
        onProjectIdChange={vi.fn()}
        onAgentGroupChange={vi.fn()}
        onModelChange={vi.fn()}
      />
    );

    const startInput = screen.getByLabelText(/дата начала/i);
    const endInput = screen.getByLabelText(/дата окончания/i);

    fireEvent.change(startInput, { target: { value: '2026-04-03' } });
    fireEvent.change(endInput, { target: { value: '2026-04-20' } });

    expect(onCustomStartDateChange).toHaveBeenCalledWith('2026-04-03');
    expect(onCustomEndDateChange).toHaveBeenCalledWith('2026-04-20');
  });

  it('marks invalid project UUID in advanced filters', async () => {
    const user = userEvent.setup();

    render(
      <ObservabilityFiltersBar
        periodPreset="last7d"
        customStartDate=""
        customEndDate=""
        compareMode="prevPeriod"
        granularity="day"
        periodLabel="16 апреля 2026 г. - 23 апреля 2026 г."
        projectId="abc"
        agentGroup=""
        model=""
        onPeriodPresetChange={vi.fn()}
        onCustomStartDateChange={vi.fn()}
        onCustomEndDateChange={vi.fn()}
        onCompareModeChange={vi.fn()}
        onGranularityChange={vi.fn()}
        onProjectIdChange={vi.fn()}
        onAgentGroupChange={vi.fn()}
        onModelChange={vi.fn()}
      />
    );

    await user.click(screen.getByRole('button', { name: /Дополнительные фильтры/i }));

    expect(screen.getByPlaceholderText(/UUID/i).getAttribute('aria-invalid')).toBe('true');
    expect(screen.getByText('Введите корректный UUID проекта')).toBeTruthy();
  });
});
