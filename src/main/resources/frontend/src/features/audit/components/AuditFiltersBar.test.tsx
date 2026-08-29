import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { EMPTY_AUDIT_URL_STATE } from '../utils/auditFilterQuery';
import { AuditFiltersBar } from './AuditFiltersBar';

describe('AuditFiltersBar', () => {
  afterEach(cleanup);

  it('показывает представление и период как выпадающие списки', async () => {
    const user = userEvent.setup();
    const onApply = vi.fn();
    render(
      <AuditFiltersBar
        value={{ ...EMPTY_AUDIT_URL_STATE }}
        eventTypes={[]}
        maxRangeDays={31}
        onApply={onApply}
      />,
    );

    const view = screen.getByLabelText('Представление') as HTMLSelectElement;
    const period = screen.getByLabelText('Период') as HTMLSelectElement;
    expect(screen.getByRole('form', { name: 'Фильтры аудита' })).toBeTruthy();
    expect(view.value).toBe('all');
    expect(period.value).toBe('24h');
    expect(screen.queryByRole('tab')).toBeNull();
    expect(screen.queryByRole('button', { name: '15 минут' })).toBeNull();

    await user.selectOptions(view, 'system');
    expect(onApply).toHaveBeenLastCalledWith(expect.objectContaining({
      view: 'system',
      categories: [],
      eventTypes: [],
      outcomes: [],
      severities: [],
    }));

    await user.selectOptions(period, '15m');
    const applied = onApply.mock.calls.at(-1)?.[0];
    expect(Date.parse(applied.to) - Date.parse(applied.from)).toBe(15 * 60_000);
  });

  it('применяет основные select-фильтры сразу после выбора значения', async () => {
    const user = userEvent.setup();
    const onApply = vi.fn();
    render(
      <AuditFiltersBar
        value={{ ...EMPTY_AUDIT_URL_STATE, view: 'security' }}
        eventTypes={[{
          eventType: 'auth.login.succeeded',
          schemaVersion: 1,
          category: 'SECURITY_ACCESS',
          severity: 'INFO',
          summaryCode: 'audit.auth.login.succeeded',
          dataClassification: 'INTERNAL',
          retentionClass: 'SECURITY',
        }]}
        maxRangeDays={31}
        onApply={onApply}
      />,
    );

    await user.selectOptions(screen.getByLabelText('Категория'), 'SECURITY_ACCESS');
    expect(onApply).toHaveBeenLastCalledWith(expect.objectContaining({
      view: 'all',
      categories: ['SECURITY_ACCESS'],
      eventId: undefined,
    }));

    await user.selectOptions(screen.getByLabelText('Тип события'), 'auth.login.succeeded');
    expect(onApply).toHaveBeenLastCalledWith(expect.objectContaining({
      eventTypes: ['auth.login.succeeded'],
      eventId: undefined,
    }));

    await user.selectOptions(screen.getByLabelText('Результат'), 'SUCCESS');
    expect(onApply).toHaveBeenLastCalledWith(expect.objectContaining({
      outcomes: ['SUCCESS'],
      eventId: undefined,
    }));

    await user.selectOptions(screen.getByLabelText('Важность'), 'INFO');
    expect(onApply).toHaveBeenLastCalledWith(expect.objectContaining({
      severities: ['INFO'],
      eventId: undefined,
    }));
    expect(onApply).toHaveBeenCalledTimes(4);
  });

  it('очищает локальный невалидный черновик, даже если применённое состояние уже пустое', async () => {
    const user = userEvent.setup();
    const onApply = vi.fn();
    render(
      <AuditFiltersBar
        value={{ ...EMPTY_AUDIT_URL_STATE }}
        eventTypes={[]}
        maxRangeDays={31}
        onApply={onApply}
      />,
    );

    const projectId = screen.getByLabelText('ID проекта');
    await user.type(projectId, 'not-a-uuid');
    await user.click(screen.getByRole('button', { name: 'Применить фильтры' }));
    const projectError = screen.getByRole('alert');
    expect(projectError.textContent).toContain('ID проекта должен быть UUID');
    expect(projectId.getAttribute('aria-invalid')).toBe('true');
    expect(projectId.getAttribute('aria-errormessage')).toBe(projectError.id);

    await user.click(screen.getByRole('button', { name: 'Сбросить' }));
    expect((screen.getByLabelText('ID проекта') as HTMLInputElement).value).toBe('');
    expect(screen.getByLabelText('ID проекта').getAttribute('aria-invalid')).toBeNull();
    expect(screen.queryByRole('alert')).toBeNull();
    expect(onApply).toHaveBeenLastCalledWith(EMPTY_AUDIT_URL_STATE);

    await user.type(screen.getByLabelText('Trace ID'), 'xyz');
    await user.click(screen.getByRole('button', { name: 'Применить фильтры' }));
    expect(screen.getByRole('alert').textContent).toContain('Trace ID должен содержать 32');
  });

  it('проверяет положительность локального периода после сброса черновика', async () => {
    const user = userEvent.setup();
    render(
      <AuditFiltersBar
        value={{ ...EMPTY_AUDIT_URL_STATE }}
        eventTypes={[]}
        maxRangeDays={31}
        onApply={vi.fn()}
      />,
    );

    fireEvent.input(screen.getByLabelText('От (локальное время)'), { target: { value: '2026-07-17T12:00' } });
    fireEvent.input(screen.getByLabelText('До (локальное время)'), { target: { value: '2026-07-17T11:00' } });
    await user.click(screen.getByRole('button', { name: 'Применить фильтры' }));

    expect(screen.getByRole('alert').textContent).toContain('Период должен быть положительным');
    expect(screen.getByLabelText('От (локальное время)').getAttribute('aria-invalid')).toBe('true');
    expect(screen.getByLabelText('До (локальное время)').getAttribute('aria-invalid')).toBe('true');
  });

  it('показывает точные фильтры рядом с основными без отдельного раскрывающегося блока', () => {
    render(
      <AuditFiltersBar
        value={{ ...EMPTY_AUDIT_URL_STATE }}
        eventTypes={[]}
        maxRangeDays={31}
        onApply={vi.fn()}
      />,
    );

    expect(screen.getByLabelText('ID проекта')).toBeTruthy();
    expect(screen.getByLabelText('Trace ID')).toBeTruthy();
    expect(screen.queryByRole('button', { name: /Точные фильтры и период/ })).toBeNull();
  });
});
