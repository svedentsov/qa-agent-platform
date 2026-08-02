import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { Eye, EyeOff } from 'lucide-react';
import { PlatformMark } from '../../components/PlatformMark';
import { useRouter } from '../../hooks/useRouter';
import { useAuthStore } from '../../state/useUserStore';
import { AuthApiError } from './authApi';
import { authReason, safeReturnTo } from './authNavigation';
import styles from './LoginPage.module.css';

type FieldErrors = Partial<Record<'username' | 'password', boolean>>;
type LoginErrorKey = 'unexpected' | 'credentials' | 'tooManyAttempts' | 'network' | 'service';

const LOGIN_COPY = {
  ru: {
    documentTitle: 'Вход · Legion',
    loadingSession: 'Проверяем защищённую сессию…',
    welcomeTitle: 'С возвращением',
    welcomeDescription: 'Войдите, чтобы продолжить работу',
    usernameLabel: 'Логин',
    usernamePlaceholder: 'Введите логин',
    passwordLabel: 'Пароль',
    passwordPlaceholder: 'Введите пароль',
    showPassword: 'Показать пароль',
    hidePassword: 'Скрыть пароль',
    checkingSession: 'Проверяем сессию…',
    signingIn: 'Входим…',
    signIn: 'Войти',
    retryIn: (seconds: number) => `Повторить через ${seconds} с`,
    validation: {
      username: 'Введите логин.',
      password: 'Введите пароль.',
    },
    errors: {
      unexpected: 'Не удалось связаться с сервером. Повторите попытку.',
      credentials: 'Не удалось войти. Проверьте логин и пароль.',
      tooManyAttempts: 'Слишком много попыток входа. Подождите перед повтором.',
      network: 'Сервер недоступен. Проверьте подключение и повторите попытку.',
      service: 'Сервис авторизации временно недоступен. Повторите попытку позже.',
    },
    statuses: {
      browserOffline: 'Нет подключения к сети. Форма станет доступна после восстановления связи.',
      serverOffline: 'Сервер авторизации недоступен. Проверьте подключение и повторите попытку.',
      sessionExpired: 'Сессия завершилась. Войдите снова, чтобы продолжить с прежней страницы.',
      passwordChanged: 'Пароль изменён. Войдите снова с новым паролем.',
      loggedOut: 'Вы безопасно вышли из системы.',
      logoutFailed: 'Локальные данные очищены, но сервер не подтвердил выход. Закройте общедоступное устройство.',
      bootstrapFailed: 'Не удалось проверить текущую сессию. Можно повторить вход.',
    },
  },
} as const;

type LoginCopy = (typeof LOGIN_COPY)['ru'];

const loginErrorMessage = (error: unknown): { key: LoginErrorKey; retryAfter?: number } => {
  if (!(error instanceof AuthApiError)) {
    return { key: 'unexpected' };
  }
  if (error.status === 401 || error.code === 'INVALID_CREDENTIALS') {
    return { key: 'credentials' };
  }
  if (error.status === 429 || error.code === 'TOO_MANY_ATTEMPTS') {
    return {
      key: 'tooManyAttempts',
      retryAfter: error.retryAfterSeconds ?? 30,
    };
  }
  if (error.status === 503 && error.code === 'AUTH_PROTECTION_UNAVAILABLE') {
    return {
      key: 'service',
      retryAfter: error.retryAfterSeconds ?? 5,
    };
  }
  if (error.isNetworkError) {
    return { key: 'network' };
  }
  return { key: 'service' };
};

export const AuthLoadingScreen = () => (
  <div className={styles.loadingScreen} role="status" aria-live="polite">
    <span className={styles.loadingMark} aria-hidden="true"><PlatformMark size={22} /></span>
    <span className={styles.loadingSpinner} aria-hidden="true" />
    <span>{LOGIN_COPY.ru.loadingSession}</span>
  </div>
);

export const LoginPage = () => {
  const { search, replace } = useRouter();
  const { status, authIssue, login, bootstrap } = useAuthStore();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<LoginErrorKey | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [retryAfter, setRetryAfter] = useState(0);
  const [isOnline, setIsOnline] = useState(() => navigator.onLine);
  const usernameRef = useRef<HTMLInputElement>(null);
  const passwordRef = useRef<HTMLInputElement>(null);
  const initialFocusApplied = useRef(false);
  const returnTo = useMemo(() => safeReturnTo(search), [search]);
  const reason = useMemo(() => authReason(search), [search]);
  const copy: LoginCopy = LOGIN_COPY.ru;

  useEffect(() => {
    const previousTitle = document.title;
    const loginTitle = copy.documentTitle;
    document.title = loginTitle;
    return () => {
      if (document.title === loginTitle) document.title = previousTitle || 'Legion';
    };
  }, [copy.documentTitle]);

  useEffect(() => {
    if (status === 'unknown') void bootstrap();
    if (status === 'authenticated') replace(returnTo);
  }, [bootstrap, replace, returnTo, status]);

  useEffect(() => {
    if (status === 'anonymous' && !initialFocusApplied.current) {
      initialFocusApplied.current = true;
      usernameRef.current?.focus();
    }
  }, [status]);

  useEffect(() => {
    const online = () => setIsOnline(true);
    const offline = () => setIsOnline(false);
    window.addEventListener('online', online);
    window.addEventListener('offline', offline);
    return () => {
      window.removeEventListener('online', online);
      window.removeEventListener('offline', offline);
    };
  }, []);

  useEffect(() => {
    if (retryAfter <= 0) return;
    const timer = window.setInterval(() => setRetryAfter((seconds) => Math.max(0, seconds - 1)), 1_000);
    return () => window.clearInterval(timer);
  }, [retryAfter > 0]);

  const validate = (): boolean => {
    const next: FieldErrors = {};
    if (!username.trim()) next.username = true;
    if (!password) next.password = true;
    setFieldErrors(next);
    if (next.username) usernameRef.current?.focus();
    else if (next.password) passwordRef.current?.focus();
    return Object.keys(next).length === 0;
  };

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setFormError(null);
    if (!validate() || isSubmitting || retryAfter > 0 || !isOnline || status === 'loading') return;

    setIsSubmitting(true);
    try {
      await login({ username: username.trim(), password });
      setPassword('');
      replace(returnTo);
    } catch (error) {
      const result = loginErrorMessage(error);
      setFormError(result.key);
      if (result.retryAfter) setRetryAfter(result.retryAfter);
    } finally {
      setIsSubmitting(false);
    }
  };

  const bootstrapBusy = status === 'unknown' || (status === 'loading' && !isSubmitting);
  const credentialsMissing = !username.trim() || !password.trim();
  const submitDisabled = credentialsMissing || bootstrapBusy || isSubmitting || retryAfter > 0 || !isOnline;
  const statusMessage = !isOnline
    ? copy.statuses.browserOffline
    : authIssue === 'offline'
      ? copy.statuses.serverOffline
      : reason === 'session-expired' || authIssue === 'session-expired'
        ? copy.statuses.sessionExpired
        : reason === 'password-changed'
          ? copy.statuses.passwordChanged
          : reason === 'logged-out'
            ? copy.statuses.loggedOut
            : reason === 'logout-failed' || authIssue === 'logout-failed'
              ? copy.statuses.logoutFailed
              : authIssue === 'bootstrap-failed'
                ? copy.statuses.bootstrapFailed
                : null;

  if (status === 'authenticated') return <AuthLoadingScreen />;

  return (
    <div
      className={styles.page}
      data-auth-scroll
      data-color-mode="light"
      data-language="ru"
      lang="ru"
    >
      <main className={styles.main}>
        <section className={styles.login} aria-labelledby="login-title" data-auth-form>
          <header className={styles.loginHeader}>
            <h1 id="login-title">
              <a
                className={styles.homeLink}
                href="/"
                onClick={(event) => {
                  event.preventDefault();
                  replace('/');
                }}
              >
                {copy.welcomeTitle}
              </a>
            </h1>
            <p>{copy.welcomeDescription}</p>
          </header>

          {(formError || statusMessage) && (
            <div className={styles.messageSlot} data-auth-message-slot>
              {formError ? (
              <div id="login-error" className={styles.errorNotice} role="alert">{copy.errors[formError]}</div>
              ) : (
                <div className={styles.notice} role="status">{statusMessage}</div>
              )}
            </div>
          )}

          <form className={styles.form} onSubmit={handleSubmit} noValidate>
            <div className={styles.field}>
              <div className={styles.fieldLabelRow}>
                <label htmlFor="auth-username">{copy.usernameLabel}</label>
                <span
                  id="auth-username-error"
                  className={`${styles.fieldError} ${fieldErrors.username ? '' : styles.fieldErrorHidden}`}
                  aria-hidden={fieldErrors.username ? undefined : true}
                >
                  {copy.validation.username}
                </span>
              </div>
              <input
                ref={usernameRef}
                id="auth-username"
                name="username"
                type="text"
                inputMode="text"
                enterKeyHint="next"
                autoComplete="username"
                autoCapitalize="none"
                spellCheck={false}
                value={username}
                placeholder={copy.usernamePlaceholder}
                aria-invalid={fieldErrors.username || undefined}
                aria-describedby={[
                  fieldErrors.username ? 'auth-username-error' : '',
                  formError ? 'login-error' : '',
                ].filter(Boolean).join(' ') || undefined}
                onChange={(event) => {
                  setUsername(event.target.value);
                  if (fieldErrors.username) setFieldErrors((current) => ({ ...current, username: false }));
                }}
              />
            </div>

            <div className={styles.field}>
              <div className={styles.fieldLabelRow}>
                <label htmlFor="auth-password">{copy.passwordLabel}</label>
                <span
                  id="auth-password-error"
                  className={`${styles.fieldError} ${fieldErrors.password ? '' : styles.fieldErrorHidden}`}
                  aria-hidden={fieldErrors.password ? undefined : true}
                >
                  {copy.validation.password}
                </span>
              </div>
              <div className={styles.passwordControl}>
                <input
                  ref={passwordRef}
                  id="auth-password"
                  name="password"
                  type={showPassword ? 'text' : 'password'}
                  enterKeyHint="go"
                  autoComplete="current-password"
                  value={password}
                  placeholder={copy.passwordPlaceholder}
                  aria-invalid={fieldErrors.password || undefined}
                  aria-describedby={[
                    fieldErrors.password ? 'auth-password-error' : '',
                    formError ? 'login-error' : '',
                  ].filter(Boolean).join(' ') || undefined}
                  onChange={(event) => {
                    setPassword(event.target.value);
                    if (fieldErrors.password) setFieldErrors((current) => ({ ...current, password: false }));
                  }}
                />
                <button
                  className={styles.passwordToggle}
                  type="button"
                  onClick={() => setShowPassword((visible) => !visible)}
                  aria-label={showPassword ? copy.hidePassword : copy.showPassword}
                  aria-pressed={showPassword}
                >
                  {showPassword ? <EyeOff size={18} /> : <Eye size={18} />}
                </button>
              </div>
            </div>

            <button
              className={styles.loginButton}
              type="submit"
              disabled={submitDisabled}
              data-button-height="auto"
            >
              {bootstrapBusy || isSubmitting ? (
                <><span className={styles.buttonSpinner} aria-hidden="true" />{bootstrapBusy ? copy.checkingSession : copy.signingIn}</>
              ) : retryAfter > 0 ? (
                copy.retryIn(retryAfter)
              ) : (
                copy.signIn
              )}
            </button>
          </form>

        </section>
      </main>
    </div>
  );
};
