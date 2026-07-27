import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { AppHeader, AppHeaderLayoutProvider } from './AppHeader';

describe('AppHeader', () => {
  it('switches the global header layout through the compact option', () => {
    const { rerender } = render(
      <AppHeader>
        <span>Заголовок</span>
      </AppHeader>,
    );

    const header = screen.getByRole('banner');
    expect(header.getAttribute('data-app-page-header')).toBe('true');
    expect(header.getAttribute('data-page-header-layout')).toBe('stacked');

    rerender(
      <AppHeader compact sticky>
        <span>Заголовок</span>
      </AppHeader>,
    );

    expect(header.getAttribute('data-page-header-layout')).toBe('compact');
    expect(header.getAttribute('data-page-header-sticky')).toBe('true');
  });

  it('inherits section defaults while allowing an explicit page override', () => {
    const { rerender } = render(
      <AppHeaderLayoutProvider compact sticky>
        <AppHeader>
          <span>Заголовок раздела</span>
        </AppHeader>
      </AppHeaderLayoutProvider>,
    );

    const header = screen.getByRole('banner');
    expect(header.getAttribute('data-page-header-layout')).toBe('compact');
    expect(header.getAttribute('data-page-header-sticky')).toBe('true');

    rerender(
      <AppHeaderLayoutProvider compact sticky>
        <AppHeader compact={false} sticky={false}>
          <span>Заголовок страницы</span>
        </AppHeader>
      </AppHeaderLayoutProvider>,
    );

    expect(header.getAttribute('data-page-header-layout')).toBe('stacked');
    expect(header.getAttribute('data-page-header-sticky')).toBeNull();
  });
});
