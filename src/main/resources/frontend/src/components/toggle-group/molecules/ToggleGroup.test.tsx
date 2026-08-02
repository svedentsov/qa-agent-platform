import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { ToggleGroup } from './ToggleGroup';

const options = [
  { id: 'audits', label: 'Аудиты' },
  { id: 'references', label: 'Источники истины' },
  { id: 'operations', label: 'Операционные метрики' },
];

describe('ToggleGroup accessibility', () => {
  it('names the radiogroup and moves selection with arrow keys', () => {
    const onChange = vi.fn();
    render(
      <ToggleGroup
        options={options}
        activeOption="audits"
        onChange={onChange}
        ariaLabel="Разделы аудита push-контента"
        persistState={false}
      />,
    );

    const group = screen.getByRole('radiogroup', {
      name: 'Разделы аудита push-контента',
    });
    const audits = screen.getByRole('radio', { name: 'Аудиты' });
    const references = screen.getByRole('radio', {
      name: 'Источники истины',
    });

    expect(audits.getAttribute('tabindex')).toBe('0');
    expect(references.getAttribute('tabindex')).toBe('-1');

    audits.focus();
    fireEvent.keyDown(audits, { key: 'ArrowRight' });

    expect(onChange).toHaveBeenCalledWith('references');
    expect(group.contains(document.activeElement)).toBe(true);
    expect(document.activeElement).toBe(references);
  });

  it('supports tab semantics and controlled panel relationships', () => {
    render(
      <ToggleGroup
        options={[{
          id: 'overview',
          label: 'Overview',
          elementId: 'push-quality-context-tab-overview',
          ariaControls: 'push-quality-run-panel',
        }]}
        activeOption="overview"
        onChange={vi.fn()}
        ariaLabel="Selected file sections"
        semanticRole="tablist"
        persistState={false}
      />,
    );

    const tabList = screen.getByRole('tablist', {
      name: 'Selected file sections',
    });
    const tab = screen.getByRole('tab', { name: 'Overview' });

    expect(tabList.contains(tab)).toBe(true);
    expect(tab.id).toBe('push-quality-context-tab-overview');
    expect(tab.getAttribute('aria-controls')).toBe('push-quality-run-panel');
    expect(tab.getAttribute('aria-selected')).toBe('true');
    expect(tab.getAttribute('data-state')).toBe('active');
    expect(tab.getAttribute('aria-checked')).toBeNull();
  });
});
