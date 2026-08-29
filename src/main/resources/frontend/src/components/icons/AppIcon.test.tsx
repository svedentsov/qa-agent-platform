import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import {
  AppIcon,
  APP_ICON_DEFAULT_SIZE,
  APP_ICON_SIZES,
  APP_ICON_STROKE_WIDTH,
  semanticIconMap,
  semanticIconNames,
  type SemanticIconName,
} from './index';

const requiredSemanticNames = [
  'add',
  'edit',
  'delete',
  'search',
  'close',
  'refresh',
  'copy',
  'open',
  'success',
  'warning',
  'error',
  'info',
  'chevron-left',
  'chevron-right',
  'chevron-up',
  'chevron-down',
  'menu',
] as const satisfies readonly SemanticIconName[];

describe('AppIcon', () => {
  it('renders a decorative icon by default with the shared visual contract', () => {
    render(<AppIcon name="add" data-testid="icon" className="actionIcon" />);

    const icon = screen.getByTestId('icon');
    expect(icon.tagName.toLowerCase()).toBe('svg');
    expect(icon.getAttribute('width')).toBe(String(APP_ICON_DEFAULT_SIZE));
    expect(icon.getAttribute('height')).toBe(String(APP_ICON_DEFAULT_SIZE));
    expect(icon.getAttribute('aria-hidden')).toBe('true');
    expect(icon.getAttribute('focusable')).toBe('false');
    expect(icon.hasAttribute('role')).toBe(false);
    expect(icon.hasAttribute('style')).toBe(false);
    expect(icon.classList.contains('actionIcon')).toBe(true);
  });

  it('uses a title as the accessible name for a meaningful icon', () => {
    render(<AppIcon name="warning" title="Требует внимания" />);

    const icon = screen.getByRole('img', { name: 'Требует внимания' });
    expect(icon.hasAttribute('aria-hidden')).toBe(false);
    expect(icon.querySelector('title')?.textContent).toBe('Требует внимания');
  });

  it('lets an explicit aria-label override the visible SVG title', () => {
    render(
      <AppIcon
        name="open"
        size={24}
        title="Открыть"
        aria-label="Открыть в новой вкладке"
      />,
    );

    const icon = screen.getByRole('img', { name: 'Открыть в новой вкладке' });
    expect(icon.getAttribute('width')).toBe('24');
    expect(icon.querySelector('title')?.textContent).toBe('Открыть');
  });

  it('exposes the complete canonical action, status, and navigation registry', () => {
    expect(APP_ICON_SIZES).toEqual([16, 20, 24]);
    expect(APP_ICON_STROKE_WIDTH).toBe(2);
    expect(semanticIconNames).toEqual(expect.arrayContaining(requiredSemanticNames));
    expect(Object.isFrozen(semanticIconMap)).toBe(true);
  });
});
