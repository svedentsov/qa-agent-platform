import React, { useState } from 'react';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Tabs, type Tab } from './Tabs';

const tabs: Tab[] = [
  { id: 'overview', label: 'Обзор', count: 3 },
  { id: 'disabled', label: 'Недоступно', disabled: true },
  { id: 'details', label: 'Подробные результаты проверки качества' },
];

afterEach(cleanup);

describe('Tabs', () => {
  it('keeps buttons out of form submission and exposes roving tab semantics', () => {
    const onChange = vi.fn();
    const onSubmit = vi.fn((event: React.FormEvent) => event.preventDefault());
    render(
      <form onSubmit={onSubmit}>
        <Tabs ariaLabel="Разделы отчёта" tabs={tabs} activeTab="overview" onChange={onChange} />
      </form>,
    );

    const tablist = screen.getByRole('tablist', { name: 'Разделы отчёта' });
    const [overview, disabled, details] = within(tablist).getAllByRole('tab');

    expect(overview.getAttribute('type')).toBe('button');
    expect(overview.tabIndex).toBe(0);
    expect(details.tabIndex).toBe(-1);
    expect((disabled as HTMLButtonElement).disabled).toBe(true);

    fireEvent.click(overview);
    expect(onChange).toHaveBeenCalledWith('overview');
    expect(onSubmit).not.toHaveBeenCalled();
  });

  it('moves focus and selection with arrows, Home and End while skipping disabled tabs', () => {
    const onChange = vi.fn();
    render(<Tabs tabs={tabs} activeTab="overview" onChange={onChange} />);
    const [overview, , details] = screen.getAllByRole('tab');

    overview.focus();
    fireEvent.keyDown(overview, { key: 'ArrowRight' });
    expect(document.activeElement).toBe(details);
    expect(onChange).toHaveBeenLastCalledWith('details');

    fireEvent.keyDown(details, { key: 'ArrowRight' });
    expect(document.activeElement).toBe(overview);
    expect(onChange).toHaveBeenLastCalledWith('overview');

    fireEvent.keyDown(overview, { key: 'End' });
    expect(document.activeElement).toBe(details);
    fireEvent.keyDown(details, { key: 'Home' });
    expect(document.activeElement).toBe(overview);
  });

  it('restores keyboard-requested focus after a stable-id unmount and remount', () => {
    const onChange = vi.fn();
    const requestAnimationFrame = vi
      .spyOn(window, 'requestAnimationFrame')
      .mockImplementation((callback) => {
        callback(0);
        return 1;
      });

    const firstMount = render(
      <Tabs
        id="persistent-report-tabs"
        tabs={tabs}
        activeTab="overview"
        onChange={onChange}
      />,
    );
    const overview = screen.getByRole('tab', { name: 'Обзор 3' });
    const details = screen.getByRole('tab', { name: 'Подробные результаты проверки качества' });

    overview.focus();
    fireEvent.keyDown(overview, { key: 'ArrowRight' });
    expect(onChange).toHaveBeenCalledWith('details');
    expect(document.activeElement).toBe(details);

    firstMount.unmount();
    render(
      <Tabs
        id="persistent-report-tabs"
        tabs={tabs}
        activeTab="details"
        onChange={onChange}
      />,
    );

    const remountedDetails = screen.getByRole('tab', {
      name: 'Подробные результаты проверки качества',
    });
    expect(requestAnimationFrame).toHaveBeenCalledOnce();
    expect(document.activeElement).toBe(remountedDetails);
  });

  it('links tabs and rendered panels with stable aria relationships', () => {
    const StatefulTabs = () => {
      const [activeTab, setActiveTab] = useState('source');
      return (
        <Tabs
          id="evidence-tabs"
          activeTab={activeTab}
          onChange={setActiveTab}
          tabs={[
            { id: 'source', label: 'Источник', panel: <p>Исходные данные</p> },
            {
              id: 'verdict',
              label: 'Вердикт',
              panelId: 'verdict-panel',
              panel: <p>Результат проверки</p>,
            },
          ]}
        />
      );
    };

    render(<StatefulTabs />);
    const sourceTab = screen.getByRole('tab', { name: 'Источник' });
    const verdictTab = screen.getByRole('tab', { name: 'Вердикт' });
    const sourcePanel = screen.getByRole('tabpanel', { name: 'Источник' });

    expect(sourceTab.getAttribute('aria-controls')).toBe(sourcePanel.id);
    expect(sourcePanel.getAttribute('aria-labelledby')).toBe(sourceTab.id);
    expect(screen.queryByRole('tabpanel', { name: 'Вердикт' })).toBeNull();

    fireEvent.click(verdictTab);
    const verdictPanel = screen.getByRole('tabpanel', { name: 'Вердикт' });
    expect(verdictTab.getAttribute('aria-selected')).toBe('true');
    expect(verdictPanel.id).toBe('verdict-panel');
    expect(verdictTab.getAttribute('aria-controls')).toBe(verdictPanel.id);
    expect(screen.queryByRole('tabpanel', { name: 'Источник' })).toBeNull();
  });

  it('offers the same long-label choices through the mobile native select', () => {
    const onChange = vi.fn();
    render(<Tabs ariaLabel="Фильтр результатов" tabs={tabs} activeTab="overview" onChange={onChange} />);

    const mobileSelect = screen.getByRole('combobox', { name: 'Фильтр результатов' });
    expect(within(mobileSelect).getByRole('option', {
      name: 'Подробные результаты проверки качества',
    })).not.toBeNull();

    fireEvent.change(mobileSelect, { target: { value: 'details' } });
    expect(onChange).toHaveBeenCalledWith('details');
  });

  it('moves compatibility highlight styles to a CSP-safe class', () => {
    const { container } = render(
      <Tabs
        tabs={tabs}
        activeTab="overview"
        onChange={() => undefined}
        highlightStyle={{ width: 120, transform: 'translateX(8px)' }}
      />,
    );

    const highlight = container.querySelector('[aria-hidden="true"]');
    expect(highlight).not.toBeNull();
    expect(highlight?.hasAttribute('style')).toBe(false);
    expect(highlight?.className).toContain('qa-csp-ds-');
  });
});
