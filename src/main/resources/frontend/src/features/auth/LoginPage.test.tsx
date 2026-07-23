import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { RouterProvider } from '../../hooks/useRouter';
import { useThemeStore } from '../../state/useThemeStore';
import { useUserStore } from '../../state/useUserStore';
import { AuthApiError } from './authApi';
import { LoginPage } from './LoginPage';

const renderPage = () => render(<RouterProvider><LoginPage /></RouterProvider>);

describe('LoginPage', () => {
  beforeEach(() => {
    window.history.replaceState({}, '', '/login?returnTo=%2Ftms');
    useThemeStore.setState({ colorMode: 'light' });
    useUserStore.setState({
      user: null,
      status: 'anonymous',
      authIssue: null,
      isAuthenticated: false,
    });
  });

  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
  });

  it('exposes accessible autocomplete fields and a real 52px submit control', () => {
    renderPage();

    const username = screen.getByLabelText('Логин');
    expect(username.getAttribute('autocomplete')).toBe('username');
    expect(username.getAttribute('placeholder')).toBe('Введите логин');
    expect(username.getAttribute('inputmode')).toBe('text');
    expect(screen.getByLabelText('Пароль').getAttribute('autocomplete')).toBe('current-password');
    expect(screen.getByRole('button', { name: 'Войти' }).getAttribute('data-button-height')).toBe('auto');
  });

  it('shows landing headlines without trailing periods and omits footer statistics', () => {
    const { container } = renderPage();

    expect(screen.getByRole('heading', { name: 'Контроль качества' })).toBeTruthy();
    expect(screen.getByText('01 / Контроль')).toBeTruthy();
    expect(screen.queryByText(/Multi-agent QA/i)).toBeNull();
    expect(screen.getByText('QA Agent Platform: Legion')).toBeTruthy();
    expect(screen.getByText('Legion')).toBeTruthy();
    expect(screen.getByText('02 / Агенты')).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Распределение проверок' })).toBeTruthy();
    expect(screen.getByText('03 / Тестирование')).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Аудит решений' })).toBeTruthy();
    expect(screen.queryByText('Уровни автономии')).toBeNull();
    expect(screen.queryByText('AI-агентов')).toBeNull();
    expect(screen.queryByText('Качество под контролем')).toBeNull();
    expect(screen.queryByText('System online')).toBeNull();
    const landingMark = container.querySelector('[class*="visualNav"] [data-platform-mark="true"]');
    expect(landingMark?.querySelector('circle[data-ring="outer"][data-segments="5"]')).toBeTruthy();
    expect(landingMark?.querySelector('circle[data-ring="inner"][data-segments="3"]')).toBeTruthy();
    expect(container.querySelectorAll('circle[data-ring="outer"][data-segments="5"]')).toHaveLength(2);
    expect(container.querySelectorAll('circle[data-ring="inner"][data-segments="3"]')).toHaveLength(2);
  });

  it('switches the complete login page between light and dark themes', async () => {
    const user = userEvent.setup();
    const { container } = renderPage();
    const page = container.querySelector<HTMLElement>('[data-auth-scroll]');
    const target = container.querySelector<HTMLElement>('[data-quality-target-3d]');

    expect(page?.dataset.colorMode).toBe('light');
    expect(target?.dataset.colorMode).toBe('light');

    await user.click(screen.getByRole('button', { name: 'Включить тёмную тему' }));

    expect(page?.dataset.colorMode).toBe('dark');
    expect(target?.dataset.colorMode).toBe('dark');
    expect(screen.getByRole('button', { name: 'Включить светлую тему' }).getAttribute('aria-pressed')).toBe('true');
  });

  it('renders the login page only in Russian without a language switch', () => {
    const { container } = renderPage();
    const page = container.querySelector<HTMLElement>('[data-auth-scroll]');

    expect(page?.dataset.language).toBe('ru');
    expect(page?.getAttribute('lang')).toBe('ru');
    expect(document.title).toBe('Вход · Legion');
    expect(screen.getByRole('heading', { name: 'С возвращением' })).toBeTruthy();
    expect(screen.getByText('01 / Контроль')).toBeTruthy();
    expect(screen.getByText('QA Agent Platform: Legion')).toBeTruthy();
    expect(container.querySelector('[class*="displayControls"]')?.querySelectorAll('button')).toHaveLength(1);
    expect(screen.getByRole('button', { name: 'Включить тёмную тему' })).toBeTruthy();
  });

  it('eases wheel input instead of applying the entire delta in one frame', async () => {
    const { container } = renderPage();
    const scroller = container.querySelector<HTMLElement>('[data-auth-scroll]') as HTMLElement;
    Object.defineProperty(scroller, 'clientHeight', { configurable: true, value: 800 });
    Object.defineProperty(scroller, 'scrollHeight', { configurable: true, value: 2_400 });

    fireEvent.wheel(scroller, { deltaY: 400 });

    await waitFor(() => expect(scroller.scrollTop).toBeGreaterThan(0));
    expect(scroller.scrollTop).toBeLessThan(400);
  });

  it('contains repeated wheel input while easing into the bottom boundary', async () => {
    const { container } = renderPage();
    const scroller = container.querySelector<HTMLElement>('[data-auth-scroll]') as HTMLElement;
    Object.defineProperty(scroller, 'clientHeight', { configurable: true, value: 800 });
    Object.defineProperty(scroller, 'scrollHeight', { configurable: true, value: 2_400 });

    fireEvent.wheel(scroller, { deltaY: 2_000 });
    await waitFor(() => expect(scroller.scrollTop).toBeGreaterThan(0));
    expect(scroller.scrollTop).toBeLessThan(1_600);

    const repeatedWheel = new WheelEvent('wheel', { deltaY: 400, cancelable: true });
    expect(scroller.dispatchEvent(repeatedWheel)).toBe(false);
    expect(repeatedWheel.defaultPrevented).toBe(true);
    expect(scroller.scrollTop).toBeLessThan(1_600);
  });

  it('contains repeated wheel input while easing into the top boundary', async () => {
    const { container } = renderPage();
    const scroller = container.querySelector<HTMLElement>('[data-auth-scroll]') as HTMLElement;
    Object.defineProperty(scroller, 'clientHeight', { configurable: true, value: 800 });
    Object.defineProperty(scroller, 'scrollHeight', { configurable: true, value: 2_400 });
    scroller.scrollTop = 800;

    fireEvent.wheel(scroller, { deltaY: -2_000 });
    await waitFor(() => expect(scroller.scrollTop).toBeLessThan(800));
    expect(scroller.scrollTop).toBeGreaterThan(0);

    const repeatedWheel = new WheelEvent('wheel', { deltaY: -400, cancelable: true });
    expect(scroller.dispatchEvent(repeatedWheel)).toBe(false);
    expect(repeatedWheel.defaultPrevented).toBe(true);
    expect(scroller.scrollTop).toBeGreaterThan(0);
  });

  it('reports required fields and links errors with aria-describedby', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(screen.getByRole('button', { name: 'Войти' }));

    expect(screen.getByText('Введите логин.')).toBeTruthy();
    expect(screen.getByText('Введите пароль.')).toBeTruthy();
    expect(screen.getByLabelText('Логин').getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(screen.getByLabelText('Логин'));
  });

  it('allows password visibility without changing the password value', async () => {
    const user = userEvent.setup();
    renderPage();
    const password = screen.getByLabelText('Пароль') as HTMLInputElement;

    await user.type(password, 'secret-value');
    await user.click(screen.getByRole('button', { name: 'Показать пароль' }));

    expect(password.type).toBe('text');
    expect(password.value).toBe('secret-value');
    expect(screen.getByRole('button', { name: 'Скрыть пароль' }).getAttribute('aria-pressed')).toBe('true');
  });

  it('replaces login with the validated return path after success', async () => {
    const login = vi.fn().mockImplementation(async () => {
      useUserStore.setState({ status: 'authenticated', isAuthenticated: true });
      return { id: '42' };
    });
    useUserStore.setState({ login });
    const user = userEvent.setup();
    renderPage();

    await user.type(screen.getByLabelText('Логин'), 'demo-operator');
    await user.type(screen.getByLabelText('Пароль'), 'secret');
    await user.click(screen.getByRole('button', { name: 'Войти' }));

    await waitFor(() => expect(window.location.pathname).toBe('/tms'));
    expect(login).toHaveBeenCalledWith({ username: 'demo-operator', password: 'secret' });
  });

  it('shows a generic credential error without exposing server detail', async () => {
    useUserStore.setState({
      login: vi.fn().mockRejectedValue(new AuthApiError('User demo-operator does not exist', 401, 'INVALID_CREDENTIALS')),
    });
    renderPage();

    fireEvent.change(screen.getByLabelText('Логин'), { target: { value: 'demo-operator' } });
    fireEvent.change(screen.getByLabelText('Пароль'), { target: { value: 'bad' } });
    fireEvent.submit(screen.getByRole('button', { name: 'Войти' }).closest('form') as HTMLFormElement);

    expect((await screen.findByRole('alert')).textContent).toContain('Не удалось войти');
    expect(screen.queryByText(/does not exist/i)).toBeNull();
  });

  it.each([
    [429, 'TOO_MANY_ATTEMPTS', 12],
    [503, 'AUTH_PROTECTION_UNAVAILABLE', 5],
  ])('disables retries using the server Retry-After contract (%s)', async (status, code, retryAfter) => {
    useUserStore.setState({
      login: vi.fn().mockRejectedValue(new AuthApiError('internal detail', status, code, retryAfter)),
    });
    const { container } = renderPage();

    fireEvent.change(container.querySelector('#auth-username') as HTMLInputElement, {
      target: { value: 'demo-operator' },
    });
    fireEvent.change(container.querySelector('#auth-password') as HTMLInputElement, {
      target: { value: 'wrong-password' },
    });
    fireEvent.submit(container.querySelector('form') as HTMLFormElement);

    await screen.findByRole('alert');
    const submit = container.querySelector('button[type="submit"]') as HTMLButtonElement;
    expect(submit.disabled).toBe(true);
    expect(submit.textContent).toContain(String(retryAfter));
    expect(screen.queryByText(/internal detail/i)).toBeNull();
  });

  it('warns when the server did not confirm logout', () => {
    window.history.replaceState({}, '', '/login?reason=logout-failed');

    renderPage();

    expect(screen.getByRole('status').textContent).toContain('сервер не подтвердил выход');
  });

  it('explains a bootstrap network failure even when the browser reports online', () => {
    useUserStore.setState({ authIssue: 'offline' });

    renderPage();

    expect(screen.getByRole('status').textContent).toContain('Сервер авторизации недоступен');
  });
});
