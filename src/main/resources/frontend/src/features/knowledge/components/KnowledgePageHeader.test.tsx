import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ComponentProps } from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { KnowledgePageHeader } from './KnowledgePageHeader';

vi.mock('./KnowledgeSpacesNav', () => ({
  KnowledgeSpacesNav: () => <div data-testid="knowledge-spaces-nav" />,
}));

const renderHeader = (overrides: Partial<ComponentProps<typeof KnowledgePageHeader>> = {}) => {
  const props: ComponentProps<typeof KnowledgePageHeader> = {
    currentSpaceId: 'space-1',
    onSelectSpace: vi.fn(),
    onCreatePage: vi.fn(),
    onUploadFiles: vi.fn(),
    ...overrides,
  };

  render(<KnowledgePageHeader {...props} />);

  return props;
};

describe('KnowledgePageHeader', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('shows all pages and files when home button is clicked', async () => {
    const user = userEvent.setup();
    const props = renderHeader();

    await user.click(screen.getByRole('button', { name: 'Показать все страницы и файлы' }));

    expect(props.onSelectSpace).toHaveBeenCalledWith(null);
  });

  it('uses open-space navigation for the home button when available', async () => {
    const user = userEvent.setup();
    const onOpenSpace = vi.fn();
    const props = renderHeader({ onOpenSpace });

    await user.click(screen.getByRole('button', { name: 'Показать все страницы и файлы' }));

    expect(onOpenSpace).toHaveBeenCalledWith(null);
    expect(props.onSelectSpace).not.toHaveBeenCalled();
  });

  it('uses the global compact page-header contract', () => {
    renderHeader();

    const header = screen.getByTestId('knowledge-spaces-nav').parentElement?.parentElement;

    expect(header?.getAttribute('data-app-page-header')).toBe('true');
    expect(header?.getAttribute('data-page-header-layout')).toBe('compact');
    expect(header?.querySelector('[data-app-page-header-leading="true"]')).toBeTruthy();
    expect(header?.querySelector('[data-app-page-header-actions="true"]')).toBeTruthy();
  });

});
