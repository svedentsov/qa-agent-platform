import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { RouterProvider } from '../hooks/useRouter';
import { RootSidebar } from './RootSidebar';

vi.mock('./SystemMetricsWidget', () => ({
  SystemMetricsWidget: () => null,
}));

class ResizeObserverMock {
  observe() {}
  unobserve() {}
  disconnect() {}
}

describe('RootSidebar keyboard navigation', () => {
  const originalResizeObserver = globalThis.ResizeObserver;
  const originalScrollIntoView = HTMLElement.prototype.scrollIntoView;

  beforeAll(() => {
    globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
    HTMLElement.prototype.scrollIntoView = () => {};
  });

  beforeEach(() => {
    window.localStorage.clear();
    window.history.pushState({}, '', '/chat');
  });

  afterEach(cleanup);

  afterAll(() => {
    globalThis.ResizeObserver = originalResizeObserver;
    HTMLElement.prototype.scrollIntoView = originalScrollIntoView;
  });

  it('keeps focus in the main sidebar after click and moves it with vertical arrows', async () => {
    const user = userEvent.setup();

    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    const nav = screen.getByRole('navigation');
    const navButtons = within(nav).getAllByRole('button');

    await user.click(navButtons[0]);

    await waitFor(() => {
      expect(document.activeElement).toBe(navButtons[0]);
    });

    await user.keyboard('{ArrowDown}');
    expect(document.activeElement).toBe(navButtons[1]);

    await user.keyboard('{ArrowUp}');
    expect(document.activeElement).toBe(navButtons[0]);
  });

  it('shows the default local user profile in the sidebar footer', () => {
    render(
      <RouterProvider>
        <RootSidebar />
      </RouterProvider>
    );

    expect(screen.queryByText('Игорь Сведенцов')).not.toBeNull();
    expect(screen.queryByText('svedentsov@gmail.com')).not.toBeNull();
  });
});
