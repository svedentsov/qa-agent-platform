import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { ToggleGroup } from '../molecules';
import { SectionNavigation } from './SectionNavigation';

describe('SectionNavigation', () => {
  it('composes shared navigation, mobile and action slots into one global row', () => {
    const { container } = render(
      <SectionNavigation
        activeItemId="overview"
        ariaLabel="Глобальная навигация разделов"
        contentRole="tablist"
        indicatorCacheKey="section-navigation-test"
        inset="none"
        mobileNavigation={<select aria-label="Мобильная навигация" defaultValue="overview"><option value="overview">Обзор</option></select>}
        actions={<button type="button">Создать раздел</button>}
        dataAttributes={{ 'data-test-section-navigation': 'true' }}
      >
        <ToggleGroup
          ariaLabel="Глобальная навигация разделов"
          options={[
            { id: 'overview', label: 'Обзор' },
            { id: 'history', label: 'История' },
          ]}
          activeOption="overview"
          onChange={() => undefined}
          persistState={false}
          semanticRole="tablist"
        />
      </SectionNavigation>,
    );

    const row = container.querySelector('[data-section-navigation="true"]');
    expect(row).not.toBeNull();
    expect(row?.getAttribute('data-section-navigation-row')).toBe('true');
    expect(row?.getAttribute('data-section-navigation-density')).toBe('default');
    expect(row?.getAttribute('data-test-section-navigation')).toBe('true');
    expect(screen.getByRole('navigation', { name: 'Глобальная навигация разделов' })).toBeTruthy();
    expect(row?.querySelector('[data-section-navigation-mobile="true"]')).not.toBeNull();
    expect(row?.querySelector('[data-section-navigation-actions="true"]')).not.toBeNull();
    expect(screen.getByRole('button', { name: 'Создать раздел' })).toBeTruthy();
  });

  it('opts embedded panels into compact navigation without changing tab behavior', () => {
    const onChange = vi.fn();
    const { container } = render(
      <SectionNavigation activeItemId="summary" ariaLabel="Правая область" density="compact">
        <ToggleGroup
          ariaLabel="Правая область"
          options={[
            { id: 'summary', label: 'Сводка' },
            { id: 'versions', label: 'Версии' },
          ]}
          activeOption="summary"
          onChange={onChange}
          persistState={false}
          semanticRole="tablist"
        />
      </SectionNavigation>,
    );

    const row = container.querySelector('[data-section-navigation-density="compact"]');
    expect(row?.className).toContain('sectionNavigationCompact');
    const nav = screen.getByRole('navigation', { name: 'Правая область' });
    expect(nav.className).toContain('toggleGroupNavInsetNone');
    expect(screen.getByRole('tab', { name: 'Сводка' }).getAttribute('aria-selected')).toBe('true');
    fireEvent.click(screen.getByRole('tab', { name: 'Версии' }));
    expect(onChange).toHaveBeenCalledWith('versions');
  });

  it('defines the compact 48px / 8px geometry matching the default 48px row', () => {
    const css = readFileSync(join(process.cwd(), 'src/components/toggle-group/styles/SectionNavigation.module.css'), 'utf8');
    const toggleCss = readFileSync(join(process.cwd(), 'src/components/toggle-group/styles/ToggleGroup.module.css'), 'utf8');
    const globalCss = readFileSync(join(process.cwd(), 'src/index.css'), 'utf8');
    const compactRule = css.match(/\.sectionNavigationCompact\s*\{([^}]*)\}/s)?.[1] ?? '';
    expect(compactRule).toContain('--section-navigation-row-height: 48px;');
    expect(compactRule).toContain('--section-navigation-row-padding-inline: 8px;');
    expect(compactRule).toContain('--toggle-group-nav-item-gap: 8px;');
    expect(compactRule).toContain('--toggle-group-nav-item-padding: 0px;');
    expect(compactRule).toContain('--toggle-group-nav-height: calc(var(--section-navigation-row-height) - 1px);');
    expect(globalCss).toContain('height: var(--section-navigation-row-height, 48px);');
    expect(toggleCss).toContain('height: var(--toggle-group-nav-height, 48px);');
    expect(toggleCss).toContain('gap: var(--toggle-group-nav-item-gap, 0px);');
    expect(toggleCss).toContain('padding: var(--toggle-group-nav-item-padding, 14px 12px);');
    expect(css).toContain('.sectionNavigation:not(.sectionNavigationCompact) .sectionNavigationDesktop');
    expect(css).toContain('.sectionNavigation:not(.sectionNavigationCompact) .sectionNavigationMobile');
  });
});
