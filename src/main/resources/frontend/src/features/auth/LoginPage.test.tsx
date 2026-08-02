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
    expect(username.getAttribute('enterkeyhint')).toBe('next');
    const password = screen.getByLabelText('Пароль');
    expect(password.getAttribute('autocomplete')).toBe('current-password');
    expect(password.getAttribute('enterkeyhint')).toBe('go');
    const submit = screen.getByRole('button', { name: 'Войти' }) as HTMLButtonElement;
    expect(submit.getAttribute('data-button-height')).toBe('auto');
    expect(submit.disabled).toBe(true);
  });

  it('renders a quiet single-screen product shell without the legacy marketing story', () => {
    const { container } = renderPage();

    expect(screen.getByRole('heading', { name: 'С возвращением' })).toBeTruthy();
    expect(screen.queryByText('Legion')).toBeNull();
    expect(screen.queryByText('Защищённый вход')).toBeNull();
    expect(screen.queryByText('© 2026 Legion')).toBeNull();
    expect(screen.queryByText('QA Agent Platform')).toBeNull();
    expect(container.querySelector('[data-quality-target-3d]')).toBeNull();
    expect(container.querySelectorAll('[data-platform-mark="true"]')).toHaveLength(0);
  });

  it('clears the login return path when the welcome title is clicked', async () => {
    const user = userEvent.setup();
    renderPage();

    const homeLink = screen.getByRole('link', { name: 'С возвращением' });
    expect(homeLink.getAttribute('href')).toBe('/');
    await user.click(homeLink);

    expect(window.location.pathname).toBe('/');
    expect(window.location.search).toBe('');
    expect(window.location.hash).toBe('');
  });

  it('keeps the login page light without changing the saved application theme', () => {
    useThemeStore.setState({ colorMode: 'dark' });
    const { container } = renderPage();
    const page = container.querySelector<HTMLElement>('[data-auth-scroll]');

    expect(page?.dataset.colorMode).toBe('light');
    expect(useThemeStore.getState().colorMode).toBe('dark');
    expect(screen.queryByRole('button', { name: /Включить (?:светлую|тёмную) тему/ })).toBeNull();
  });

  it('renders the login page only in Russian without a language switch', () => {
    const { container } = renderPage();
    const page = container.querySelector<HTMLElement>('[data-auth-scroll]');

    expect(page?.dataset.language).toBe('ru');
    expect(page?.getAttribute('lang')).toBe('ru');
    expect(document.title).toBe('Вход · Legion');
    expect(screen.getByRole('heading', { name: 'С возвращением' })).toBeTruthy();
    expect(screen.getByText('Войдите, чтобы продолжить работу')).toBeTruthy();
    expect(container.querySelectorAll('header button')).toHaveLength(0);
  });

  it('enables submission only when both fields contain meaningful values', async () => {
    const user = userEvent.setup();
    renderPage();
    const username = screen.getByLabelText('Логин');
    const password = screen.getByLabelText('Пароль');
    const submit = screen.getByRole('button', { name: 'Войти' }) as HTMLButtonElement;

    expect(submit.disabled).toBe(true);
    await user.type(username, 'demo-operator');
    expect(submit.disabled).toBe(true);
    await user.type(password, 'secret');
    expect(submit.disabled).toBe(false);
    await user.clear(username);
    await user.type(username, '   ');
    expect(submit.disabled).toBe(true);
    await user.clear(username);
    await user.type(username, 'demo-operator');
    await user.clear(password);
    await user.type(password, '   ');
    expect(submit.disabled).toBe(true);
  });

  it('reports required fields and links errors with aria-describedby for defensive submissions', () => {
    const { container } = renderPage();
    fireEvent.submit(container.querySelector('form') as HTMLFormElement);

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
