import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from '@testing-library/react';
import React, { useState } from 'react';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TableNumberRangeFilterControl } from './TableNumberRangeFilterControl';

const Harness = () => {
  const [minimumValue, setMinimumValue] = useState('');
  const [maximumValue, setMaximumValue] = useState('');
  return (
    <TableNumberRangeFilterControl
      label="Оценка"
      minimum={0}
      maximum={100}
      step={0.1}
      minimumValue={minimumValue}
      maximumValue={maximumValue}
      onApply={(minimum, maximum) => {
        setMinimumValue(minimum);
        setMaximumValue(maximum);
      }}
      onClear={() => {
        setMinimumValue('');
        setMaximumValue('');
      }}
      ariaLabel="Фильтр по оценке"
      popoverLabel="Интервал оценки"
      title="Оценка"
      sliderAriaLabel="Ползунок интервала оценки"
      minimumInputAriaLabel="Оценка от"
      maximumInputAriaLabel="Оценка до"
      valueUnit="баллов"
      allValuesLabel="Все оценки"
    />
  );
};

describe('TableNumberRangeFilterControl', () => {
  beforeEach(() => {
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
  });

  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
  });

  it('validates, applies and clears a numeric range', () => {
    render(<Harness />);

    const inactiveGroup = screen.getByRole('group', {
      name: 'Фильтр по оценке: Все оценки',
    });
    expect(within(inactiveGroup).getAllByRole('button')).toHaveLength(1);
    expect(inactiveGroup.querySelector('svg')).toBeNull();
    const inactiveTrigger = within(inactiveGroup).getByRole('button', {
      name: 'Фильтр по оценке: Все оценки',
    });
    expect(inactiveTrigger.textContent).toBe('Все оценки');
    fireEvent.click(inactiveTrigger);
    expect(screen.getByRole('button', { name: 'Все оценки' })).toBeTruthy();
    let minimumInput = screen.getByRole('spinbutton', {
      name: 'Оценка от',
    }) as HTMLInputElement;
    let maximumInput = screen.getByRole('spinbutton', {
      name: 'Оценка до',
    }) as HTMLInputElement;
    fireEvent.change(minimumInput, { target: { value: '0' } });
    fireEvent.change(maximumInput, { target: { value: '100' } });
    fireEvent.click(screen.getByRole('button', { name: 'Применить' }));
    expect(screen.getByRole('group', {
      name: 'Фильтр по оценке: Все оценки',
    })).toBeTruthy();
    expect(screen.queryByRole('button', {
      name: 'Сбросить фильтр по оценке',
    })).toBeNull();

    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по оценке: Все оценки',
    }));
    minimumInput = screen.getByRole('spinbutton', {
      name: 'Оценка от',
    }) as HTMLInputElement;
    maximumInput = screen.getByRole('spinbutton', {
      name: 'Оценка до',
    }) as HTMLInputElement;

    fireEvent.change(minimumInput, { target: { value: '80' } });
    fireEvent.change(maximumInput, { target: { value: '90' } });
    const slider = screen.getByRole('group', {
      name: 'Ползунок интервала оценки',
    });
    const activeTrack = slider.querySelector<SVGRectElement>(
      '[data-table-number-range-active-track="true"]',
    );
    expect(activeTrack?.getAttribute('x')).toBe('80');
    expect(activeTrack?.getAttribute('width')).toBe('10');

    fireEvent.change(minimumInput, { target: { value: '95' } });
    expect(screen.getByRole('alert').textContent).toBe(
      'Значение «От» не может быть больше значения «До»',
    );
    expect(screen.getByRole('button', { name: 'Применить' })
      .hasAttribute('disabled')).toBe(true);

    fireEvent.change(minimumInput, { target: { value: '80' } });
    fireEvent.click(screen.getByRole('button', { name: 'Применить' }));
    const activeGroup = screen.getByRole('group', {
      name: 'Фильтр по оценке: 80–90',
    });
    expect(within(activeGroup).getAllByRole('button')).toHaveLength(2);
    const clearButton = within(activeGroup).getByRole('button', {
      name: 'Сбросить фильтр по оценке',
    });
    expect(clearButton.getAttribute('data-table-filter-clear-badge')).toBe(
      'true',
    );
    expect(clearButton.getAttribute('data-button-height')).toBe('auto');
    expect(clearButton.textContent).toBe('1');
    expect(clearButton.querySelector('svg')).toBeTruthy();
    fireEvent.click(clearButton);
    expect(screen.getByRole('group', {
      name: 'Фильтр по оценке: Все оценки',
    })).toBeTruthy();
  });
});
