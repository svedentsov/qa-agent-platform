import { fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useSidebarStore } from '../state/useSidebarStore';
import { SidebarButton } from './SidebarButton';

describe('SidebarButton collapsed tooltip', () => {
  beforeEach(() => {
    useSidebarStore.setState({ isCollapsed: true });
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockReturnValue({
      x: 8,
      y: 12,
      top: 12,
      left: 8,
      right: 40,
      bottom: 44,
      width: 32,
      height: 32,
      toJSON: () => ({}),
    });
  });

  afterEach(() => {
    document.getElementById('tooltip-root')?.remove();
    vi.restoreAllMocks();
    useSidebarStore.setState({ isCollapsed: false });
  });

  it('shows the tooltip on keyboard focus without inline geometry', () => {
    render(<SidebarButton label="Аудит" />);
    const trigger = screen.getByRole('button', { name: 'Аудит' });

    fireEvent.focus(trigger);

    const tooltip = screen.getByRole('tooltip');
    expect(trigger.getAttribute('aria-describedby')).toBe(tooltip.id);
    expect(tooltip.className).toContain('qa-csp-ds-');
    expect(tooltip.getAttribute('style')).toBeNull();

    fireEvent.blur(trigger);
    expect(trigger.getAttribute('aria-describedby')).toBeNull();
  });
});
