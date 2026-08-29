import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from '@testing-library/react';
import React, { useState } from 'react';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TableOptionFilterControl } from './TableOptionFilterControl';

const OPTIONS = [
  {
    value: 'COMPLETED',
    label: 'Рассчитано',
    count: 1_245,
    countTone: 'success',
  },
  {
    value: 'FAILED',
    label: 'Ошибка',
    count: 7,
    countTone: 'danger',
  },
  {
    value: 'ABSTAINED',
    label: 'Без оценки',
    count: 0,
    countTone: 'info',
  },
] as const;

const Harness = () => {
  const [value, setValue] = useState<string | null>(null);
  return (
    <TableOptionFilterControl
      label="Статус"
      value={value}
      options={OPTIONS}
      onChange={setValue}
      ariaLabel="Фильтр по статусу"
      popoverLabel="Выбор статуса"
      allOptionsLabel="Все статусы"
    />
  );
};

const MultipleHarness = () => {
  const [values, setValues] = useState<string[]>([]);
  return (
    <TableOptionFilterControl
      label="Статус"
      multiple
      values={values}
      options={OPTIONS}
      onValuesChange={setValues}
      ariaLabel="Фильтр по статусу"
      popoverLabel="Выбор статуса"
      allOptionsLabel="Все статусы"
    />
  );
};

const ExclusionHarness = () => {
  const [values, setValues] = useState<string[]>([]);
  const [selectionMode, setSelectionMode] = useState<'include' | 'exclude'>(
    'include',
  );
  return (
    <TableOptionFilterControl
      label="Проверка"
      multiple
      values={values}
      options={OPTIONS}
      onValuesChange={setValues}
      selectionMode={selectionMode}
      onSelectionModeChange={setSelectionMode}
      selectionModeLabel="Исключать выбранные проверки"
      ariaLabel="Фильтр по проверке"
      popoverLabel="Выбор проверки"
      allOptionsLabel="Все проверки"
    />
  );
};

describe('TableOptionFilterControl', () => {
  beforeEach(() => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
  });

  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
  });

  it('selects and clears an option without a trailing icon', () => {
    render(<Harness />);

    const inactiveGroup = screen.getByRole('group', {
      name: 'Фильтр по статусу: Все статусы',
    });
    expect(within(inactiveGroup).getAllByRole('button')).toHaveLength(1);
    expect(inactiveGroup.querySelector('svg')).toBeNull();

    const inactiveTrigger = within(inactiveGroup).getByRole('button', {
      name: 'Фильтр по статусу: Все статусы',
    });
    expect(inactiveTrigger.textContent).toBe('Все статусы');
    fireEvent.click(inactiveTrigger);
    expect(screen.getByRole('button', { name: 'Все статусы' })).toBeTruthy();
    expect(screen.getByRole('radiogroup', {
      name: 'Выбор статуса',
    }).querySelector('svg')).toBeNull();
    fireEvent.click(screen.getByRole('radio', { name: 'Ошибка' }));

    const activeGroup = screen.getByRole('group', {
      name: 'Фильтр по статусу: Ошибка',
    });
    expect(within(activeGroup).getAllByRole('button')).toHaveLength(2);
    const clearButton = within(activeGroup).getByRole('button', {
      name: 'Сбросить фильтр по статусу',
    });
    expect(clearButton.getAttribute('data-table-filter-clear-badge'))
      .toBe('true');
    expect(clearButton.textContent).toBe('7');
    expect(screen.queryByRole('radiogroup', {
      name: 'Выбор статуса',
    })).toBeNull();

    fireEvent.click(clearButton);
    expect(screen.getByRole('group', {
      name: 'Фильтр по статусу: Все статусы',
    })).toBeTruthy();
  });

  it('supports arrow-key navigation between options', () => {
    render(<Harness />);
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по статусу: Все статусы',
    }));
    const completed = screen.getByRole('radio', { name: 'Рассчитано' });
    const failed = screen.getByRole('radio', { name: 'Ошибка' });
    completed.focus();
    fireEvent.keyDown(completed, { key: 'ArrowDown' });
    expect(document.activeElement).toBe(failed);
  });

  it('keeps the popover open while selecting multiple options', () => {
    render(<MultipleHarness />);
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по статусу: Все статусы',
    }));

    const completed = screen.getByRole('checkbox', { name: 'Рассчитано' });
    const failed = screen.getByRole('checkbox', { name: 'Ошибка' });
    fireEvent.click(completed);
    fireEvent.click(failed);

    expect(completed.getAttribute('aria-checked')).toBe('true');
    expect(failed.getAttribute('aria-checked')).toBe('true');
    expect(screen.getByRole('group', {
      name: 'Фильтр по статусу: Выбрано: 2',
    })).toBeTruthy();
    expect(screen.getByRole('group', { name: 'Выбор статуса' })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Сбросить фильтр по статусу',
    }).textContent).toBe('1252');

    fireEvent.click(screen.getByRole('button', { name: 'Все статусы' }));
    expect(screen.queryByRole('group', { name: 'Выбор статуса' })).toBeNull();
    expect(screen.getByRole('group', {
      name: 'Фильтр по статусу: Все статусы',
    })).toBeTruthy();
  });

  it('shows formatted colored counts for every option', () => {
    render(<Harness />);
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по статусу: Все статусы',
    }));

    const completed = screen.getByRole('radio', { name: 'Рассчитано' });
    const completedCount = within(completed).getByTitle(/Всего записей:/);
    expect(completedCount.textContent?.replace(/\s/g, '')).toBe('1245');
    expect(completedCount.getAttribute('data-tone')).toBe('success');
    expect(completed.getAttribute('aria-describedby'))
      .toBe(completedCount.id);

    const failedCount = within(screen.getByRole('radio', {
      name: 'Ошибка',
    })).getByTitle(/Всего записей:/);
    expect(failedCount.textContent).toBe('7');
    expect(failedCount.getAttribute('data-tone')).toBe('danger');

    const emptyCount = within(screen.getByRole('radio', {
      name: 'Без оценки',
    })).getByTitle(/Всего записей:/);
    expect(emptyCount.textContent).toBe('0');
    expect(emptyCount.parentElement?.getAttribute('data-empty')).toBe('true');
  });

  it('switches selected options between inclusion and exclusion', () => {
    render(<ExclusionHarness />);
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по проверке: Все проверки',
    }));

    const modeSwitch = screen.getByRole('switch', {
      name: 'Исключать выбранные проверки',
    });
    expect(modeSwitch.getAttribute('aria-checked')).toBe('false');
    fireEvent.click(screen.getByRole('checkbox', { name: 'Ошибка' }));
    fireEvent.click(modeSwitch);

    expect(modeSwitch.getAttribute('aria-checked')).toBe('true');
    expect(screen.getByRole('checkbox', {
      name: 'Ошибка',
    }).getAttribute('aria-checked')).toBe('true');
    expect(screen.getByRole('group', {
      name: 'Фильтр по проверке: Исключено: 1',
    })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: 'Все проверки' }));
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по проверке: Все проверки',
    }));
    expect(screen.getByRole('switch', {
      name: 'Исключать выбранные проверки',
    }).getAttribute('aria-checked')).toBe('false');
  });
});
