import { act, cleanup, fireEvent, render, screen } from '@testing-library/react';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { RouterProvider } from '../hooks/useRouter';
import {
  getCompactRootSidebarMaximumWidth,
  getRootSidebarDragWidth,
  ROOT_SIDEBAR_COLLAPSE_THRESHOLD,
  ROOT_SIDEBAR_DEFAULT_WIDTH,
  ROOT_SIDEBAR_KEYBOARD_STEP,
  ROOT_SIDEBAR_MAX_WIDTH,
  ROOT_SIDEBAR_MIN_WIDTH,
  useSidebarStore,
} from '../state/useSidebarStore';
import { useUserStore } from '../state/useUserStore';
import { RootSidebar } from './RootSidebar';

vi.mock('./SystemMetricsWidget', () => ({
  SystemMetricsWidget: () => null,
}));

class ResizeObserverMock {
  observe() {}
  unobserve() {}
  disconnect() {}
}

describe('изменение ширины RootSidebar', () => {
  const originalResizeObserver = globalThis.ResizeObserver;
  const originalScrollIntoView = HTMLElement.prototype.scrollIntoView;
  const originalPointerEvent = globalThis.PointerEvent;

  beforeAll(() => {
    globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
    globalThis.PointerEvent = MouseEvent as unknown as typeof PointerEvent;
    HTMLElement.prototype.scrollIntoView = () => {};
  });

  beforeEach(() => {
    window.localStorage.clear();
    useSidebarStore.setState({
      isCollapsed: false,
      expandedWidth: ROOT_SIDEBAR_DEFAULT_WIDTH,
      openGroupIds: [],
    });
    useUserStore.setState({
      user: {
        id: 'qa-lead',
        username: 'qa.lead@example.test',
        name: 'QA Lead',
        email: 'qa.lead@example.test',
        initials: 'QL',
        roles: ['QA_LEAD'],
      },
      status: 'authenticated',
      authIssue: null,
      isAuthenticated: true,
    });
    window.history.pushState({}, '', '/chat');
  });

  afterEach(() => {
    cleanup();
    document.documentElement.classList.remove('sidebar-resizing');
    document.documentElement.style.removeProperty('--root-sidebar-drag-width');
    document.documentElement.style.removeProperty('--root-sidebar-expanded-width');
  });

  afterAll(() => {
    globalThis.ResizeObserver = originalResizeObserver;
    globalThis.PointerEvent = originalPointerEvent;
    HTMLElement.prototype.scrollIntoView = originalScrollIntoView;
  });

  const renderSidebar = () => render(
    <RouterProvider>
      <RootSidebar />
    </RouterProvider>
  );

  it('сохраняет диапазон изменения ширины в компактном overlay', () => {
    expect(getCompactRootSidebarMaximumWidth(800)).toBe(ROOT_SIDEBAR_MAX_WIDTH);
    expect(getCompactRootSidebarMaximumWidth(600)).toBe(ROOT_SIDEBAR_MAX_WIDTH);
    expect(getCompactRootSidebarMaximumWidth(400)).toBe(352);
    expect(getCompactRootSidebarMaximumWidth(240)).toBe(ROOT_SIDEBAR_MIN_WIDTH);
  });

  it('предоставляет доступный разделитель с текущей шириной и границами', () => {
    renderSidebar();

    const separator = screen.getByRole('separator', { name: 'Изменить ширину главного меню' });

    expect(separator.getAttribute('aria-orientation')).toBe('vertical');
    expect(separator.getAttribute('aria-valuemin')).toBe('0');
    expect(separator.getAttribute('aria-valuemax')).toBe(String(ROOT_SIDEBAR_MAX_WIDTH));
    expect(separator.getAttribute('aria-valuenow')).toBe(String(ROOT_SIDEBAR_DEFAULT_WIDTH));
    expect(separator.getAttribute('tabindex')).toBe('0');
  });

  it('изменяет ширину стрелками, сворачивает через Home и раскрывает через End', () => {
    renderSidebar();

    const separator = screen.getByRole('separator', { name: 'Изменить ширину главного меню' });

    fireEvent.keyDown(separator, { key: 'ArrowRight' });
    expect(useSidebarStore.getState().expandedWidth).toBe(
      ROOT_SIDEBAR_DEFAULT_WIDTH + ROOT_SIDEBAR_KEYBOARD_STEP
    );

    fireEvent.keyDown(separator, { key: 'Home' });
    expect(useSidebarStore.getState().isCollapsed).toBe(true);
    expect(useSidebarStore.getState().expandedWidth).toBe(
      ROOT_SIDEBAR_DEFAULT_WIDTH + ROOT_SIDEBAR_KEYBOARD_STEP
    );

    fireEvent.keyDown(separator, { key: 'ArrowRight' });
    expect(useSidebarStore.getState().isCollapsed).toBe(false);

    fireEvent.keyDown(separator, { key: 'End' });
    expect(useSidebarStore.getState().expandedWidth).toBe(ROOT_SIDEBAR_MAX_WIDTH);
  });

  it('изменяет ширину перетаскиванием и фиксирует значение после pointerup', () => {
    renderSidebar();

    const separator = screen.getByRole('separator', { name: 'Изменить ширину главного меню' });
    fireEvent.pointerDown(separator, { pointerId: 1, button: 0, clientX: ROOT_SIDEBAR_DEFAULT_WIDTH });
    fireEvent.pointerMove(separator, { pointerId: 1, buttons: 1, clientX: ROOT_SIDEBAR_DEFAULT_WIDTH + 100 });

    expect(document.documentElement.classList.contains('sidebar-resizing')).toBe(true);
    expect(separator.getAttribute('aria-valuenow')).toBe(String(ROOT_SIDEBAR_DEFAULT_WIDTH + 100));

    fireEvent.pointerUp(separator, { pointerId: 1, clientX: ROOT_SIDEBAR_DEFAULT_WIDTH + 100 });

    expect(useSidebarStore.getState().expandedWidth).toBe(ROOT_SIDEBAR_DEFAULT_WIDTH + 100);
    expect(document.documentElement.style.getPropertyValue('--root-sidebar-expanded-width')).toBe(
      `${ROOT_SIDEBAR_DEFAULT_WIDTH + 100}px`
    );
    expect(document.documentElement.classList.contains('sidebar-resizing')).toBe(false);
  });

  it('сбрасывает ширину двойным кликом и сохраняет значение в localStorage', () => {
    useSidebarStore.setState({ expandedWidth: 360 });
    renderSidebar();

    const separator = screen.getByRole('separator', { name: 'Изменить ширину главного меню' });
    fireEvent.doubleClick(separator);

    expect(useSidebarStore.getState().expandedWidth).toBe(ROOT_SIDEBAR_DEFAULT_WIDTH);
    expect(window.localStorage.getItem('sidebar-state')).toContain(
      `\"expandedWidth\":${ROOT_SIDEBAR_DEFAULT_WIDTH}`
    );
  });

  it('сворачивает раскрытое меню двойным кликом при дефолтной ширине', () => {
    renderSidebar();

    const separator = screen.getByRole('separator', { name: 'Изменить ширину главного меню' });
    fireEvent.doubleClick(separator);

    expect(useSidebarStore.getState().isCollapsed).toBe(true);
    expect(useSidebarStore.getState().expandedWidth).toBe(ROOT_SIDEBAR_DEFAULT_WIDTH);
    expect(separator.getAttribute('aria-valuenow')).toBe('0');
    expect(window.localStorage.getItem('sidebar-state')).toContain('"isCollapsed":true');
  });

  it('оставляет разделитель доступным в свернутом состоянии и восстанавливает сохраненную ширину', () => {
    useSidebarStore.setState({ expandedWidth: 360 });
    renderSidebar();

    act(() => useSidebarStore.getState().collapse());
    const separator = screen.getByRole('separator', { name: 'Изменить ширину главного меню' });
    expect(separator.getAttribute('aria-valuenow')).toBe('0');
    expect(separator.getAttribute('aria-valuetext')).toBe('Меню свёрнуто');

    fireEvent.keyDown(separator, { key: 'ArrowRight' });
    expect(useSidebarStore.getState().isCollapsed).toBe(false);
    expect(useSidebarStore.getState().expandedWidth).toBe(360);
  });

  it('возвращает меню к исходной ширине из промежуточной недопустимой зоны', () => {
    renderSidebar();

    const separator = screen.getByRole('separator', { name: 'Изменить ширину главного меню' });
    fireEvent.pointerDown(separator, { pointerId: 2, button: 0, clientX: ROOT_SIDEBAR_DEFAULT_WIDTH });
    fireEvent.pointerMove(separator, { pointerId: 2, buttons: 1, clientX: 160 });

    expect(separator.getAttribute('data-resize-intent')).toBe('snap-back');
    expect(separator.getAttribute('aria-valuenow')).toBe(String(getRootSidebarDragWidth(160)));

    fireEvent.pointerMove(separator, { pointerId: 2, buttons: 0, clientX: 160 });

    expect(useSidebarStore.getState().isCollapsed).toBe(false);
    expect(useSidebarStore.getState().expandedWidth).toBe(ROOT_SIDEBAR_MIN_WIDTH);
    expect(document.documentElement.classList.contains('sidebar-resize-snapping')).toBe(false);
    expect(document.documentElement.classList.contains('sidebar-resizing')).toBe(false);
  });

  it('сворачивает меню перетаскиванием за порог и сохраняет ширину раскрытого состояния', () => {
    renderSidebar();

    const separator = screen.getByRole('separator', { name: 'Изменить ширину главного меню' });
    fireEvent.pointerDown(separator, { pointerId: 3, button: 0, clientX: ROOT_SIDEBAR_DEFAULT_WIDTH });
    fireEvent.pointerMove(separator, { pointerId: 3, buttons: 1, clientX: ROOT_SIDEBAR_COLLAPSE_THRESHOLD });

    expect(useSidebarStore.getState().isCollapsed).toBe(true);
    expect(document.documentElement.classList.contains('sidebar-collapsed')).toBe(true);
    expect(separator.getAttribute('data-resize-intent')).toBe('collapse');

    fireEvent.pointerMove(separator, { pointerId: 3, buttons: 1, clientX: 160 });
    expect(useSidebarStore.getState().isCollapsed).toBe(false);
    expect(document.documentElement.classList.contains('sidebar-collapsed')).toBe(false);
    expect(separator.getAttribute('data-resize-intent')).toBe('snap-back');

    fireEvent.pointerMove(separator, { pointerId: 3, buttons: 1, clientX: ROOT_SIDEBAR_COLLAPSE_THRESHOLD });
    expect(useSidebarStore.getState().isCollapsed).toBe(true);
    fireEvent.pointerUp(separator, { pointerId: 3, clientX: ROOT_SIDEBAR_COLLAPSE_THRESHOLD });

    expect(useSidebarStore.getState().isCollapsed).toBe(true);
    expect(useSidebarStore.getState().expandedWidth).toBe(ROOT_SIDEBAR_DEFAULT_WIDTH);
    expect(separator.getAttribute('aria-valuenow')).toBe('0');
  });

  it('раскрывает меню перетаскиванием границы свернутого состояния', () => {
    useSidebarStore.setState({ isCollapsed: true, expandedWidth: 360 });
    renderSidebar();

    const separator = screen.getByRole('separator', { name: 'Изменить ширину главного меню' });
    fireEvent.pointerDown(separator, { pointerId: 4, button: 0, clientX: 0 });
    fireEvent.pointerMove(separator, { pointerId: 4, buttons: 1, clientX: ROOT_SIDEBAR_COLLAPSE_THRESHOLD - 1 });

    expect(useSidebarStore.getState().isCollapsed).toBe(true);
    expect(separator.getAttribute('aria-valuenow')).toBe('0');

    fireEvent.pointerMove(separator, { pointerId: 4, buttons: 1, clientX: 100 });

    expect(useSidebarStore.getState().isCollapsed).toBe(false);
    expect(separator.getAttribute('aria-valuenow')).toBe(String(getRootSidebarDragWidth(100)));

    fireEvent.pointerUp(separator, { pointerId: 4, clientX: 100 });

    expect(useSidebarStore.getState().isCollapsed).toBe(false);
    expect(useSidebarStore.getState().expandedWidth).toBe(ROOT_SIDEBAR_MIN_WIDTH);
  });
});
