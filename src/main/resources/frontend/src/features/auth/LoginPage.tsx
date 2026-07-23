import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { Eye, EyeOff, Moon, Sun } from 'lucide-react';
import { PlatformMark } from '../../components/PlatformMark';
import { useRouter } from '../../hooks/useRouter';
import { useThemeStore } from '../../state/useThemeStore';
import { useAuthStore } from '../../state/useUserStore';
import { AuthApiError } from './authApi';
import { authReason, safeReturnTo } from './authNavigation';
import { QualityTarget3D } from './QualityTarget3D';
import styles from './LoginPage.module.css';

type FieldErrors = Partial<Record<'username' | 'password', boolean>>;
type LoginErrorKey = 'unexpected' | 'credentials' | 'tooManyAttempts' | 'network' | 'service';

const LOGIN_COPY = {
  ru: {
    documentTitle: 'Вход · Legion',
    loadingSession: 'Проверяем защищённую сессию…',
    index: ['Контроль', 'Агенты', 'Тестирование'],
    brandCaption: 'Контур управления / 2026',
    hoverHint: 'наведите на мишень · прокручивайте сцену',
    hud: ['РЕЖИМ: УПРАВЛЯЕМЫЙ', 'ЯДРО: ГОТОВО', 'ТРАССИРОВКА: АКТИВНА'],
    stories: [
      {
        number: '01 / Контроль',
        title: 'Контроль качества',
        description: 'Единый контур для тестирования, управления и наблюдения за AI-агентами.',
      },
      {
        number: '02 / Агенты',
        title: 'Распределение проверок',
        description: 'Оркестраторы распределяют проверки между автономными агентами и сохраняют единый контекст качества.',
        facts: [
          { value: '80+', label: 'специализированных ролей' },
          { value: '6', label: 'уровней автономии' },
        ],
      },
      {
        number: '03 / Тестирование',
        title: 'Аудит решений',
        description: 'Тесты, метрики, причины и согласования собираются в проверяемый маршрут от изменения до релиза.',
        facts: [
          { value: '24/7', label: 'наблюдение за качеством' },
          { value: '1', label: 'управляемый контур' },
        ],
      },
    ],
    themeToLight: 'Включить светлую тему',
    themeToDark: 'Включить тёмную тему',
    welcomeTitle: 'С возвращением',
    welcomeDescription: 'Войдите в аккаунт, чтобы продолжить',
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
// Matches the 2-second exponential easing used by the reference Lenis setup:
// 1 - 2^(-10t), where t reaches 1 after two seconds.
const WHEEL_SCROLL_RESPONSE = Math.LN2 * 5;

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
    <span className={styles.brandMark} aria-hidden="true"><PlatformMark /></span>
    <span className={styles.loadingSpinner} aria-hidden="true" />
    <span>{LOGIN_COPY.ru.loadingSession}</span>
  </div>
);

export const LoginPage = () => {
  const { search, replace } = useRouter();
  const { colorMode, setColorMode } = useThemeStore();
  const { status, authIssue, login, bootstrap } = useAuthStore();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [formError, setFormError] = useState<LoginErrorKey | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [retryAfter, setRetryAfter] = useState(0);
  const [isOnline, setIsOnline] = useState(() => navigator.onLine);
  const [activeVisualStory, setActiveVisualStory] = useState(0);
  const pageRef = useRef<HTMLDivElement>(null);
  const loginRef = useRef<HTMLElement>(null);
  const usernameRef = useRef<HTMLInputElement>(null);
  const passwordRef = useRef<HTMLInputElement>(null);
  const initialFocusApplied = useRef(false);
  const returnTo = useMemo(() => safeReturnTo(search), [search]);
  const reason = useMemo(() => authReason(search), [search]);
  const copy: LoginCopy = LOGIN_COPY.ru;
  const toggleColorMode = useCallback(() => {
    setColorMode(colorMode === 'dark' ? 'light' : 'dark');
  }, [colorMode, setColorMode]);

  useEffect(() => {
    const previousTitle = document.title;
    const loginTitle = copy.documentTitle;
    document.title = loginTitle;
    return () => {
      if (document.title === loginTitle) document.title = previousTitle || 'Legion';
    };
  }, [copy.documentTitle]);

  useLayoutEffect(() => {
    const page = pageRef.current;
    const login = loginRef.current;
    if (!page || !login) return;

    const updateLoginEdge = () => {
      const pageLeft = page.getBoundingClientRect().left;
      const loginLeft = login.getBoundingClientRect().left;
      page.style.setProperty('--auth-login-left', `${Math.max(0, loginLeft - pageLeft)}px`);
    };

    updateLoginEdge();
    const resizeObserver = typeof ResizeObserver === 'undefined'
      ? null
      : new ResizeObserver(updateLoginEdge);
    resizeObserver?.observe(page);
    resizeObserver?.observe(login);
    window.addEventListener('resize', updateLoginEdge);

    return () => {
      resizeObserver?.disconnect();
      window.removeEventListener('resize', updateLoginEdge);
    };
  }, []);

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

  useEffect(() => {
    const scroller = pageRef.current;
    if (!scroller) return;

    let animationFrame = 0;
    const updateActiveStory = () => {
      animationFrame = 0;
      const viewportCenter = scroller.getBoundingClientRect().top + scroller.clientHeight * 0.5;
      const stories = Array.from(scroller.querySelectorAll<HTMLElement>('[data-visual-story]'));
      let closestStory = 0;
      let closestDistance = Number.POSITIVE_INFINITY;

      stories.forEach((story, index) => {
        const bounds = story.getBoundingClientRect();
        const distance = Math.abs(bounds.top + bounds.height * 0.5 - viewportCenter);
        if (distance < closestDistance) {
          closestDistance = distance;
          closestStory = index;
        }
      });
      setActiveVisualStory((current) => current === closestStory ? current : closestStory);
    };
    const handleScroll = () => {
      if (!animationFrame) animationFrame = window.requestAnimationFrame(updateActiveStory);
    };

    updateActiveStory();
    scroller.addEventListener('scroll', handleScroll, { passive: true });
    window.addEventListener('resize', handleScroll);
    return () => {
      if (animationFrame) window.cancelAnimationFrame(animationFrame);
      scroller.removeEventListener('scroll', handleScroll);
      window.removeEventListener('resize', handleScroll);
    };
  }, []);

  useEffect(() => {
    const scroller = pageRef.current;
    if (!scroller || window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return;

    let animationFrame = 0;
    let targetScroll = scroller.scrollTop;
    let renderedScroll = scroller.scrollTop;
    let previousTimestamp = 0;

    const stopAnimation = () => {
      if (animationFrame) window.cancelAnimationFrame(animationFrame);
      animationFrame = 0;
      targetScroll = scroller.scrollTop;
      renderedScroll = scroller.scrollTop;
      previousTimestamp = 0;
    };

    const animateScroll = (timestamp: number) => {
      const deltaSeconds = previousTimestamp
        ? Math.min((timestamp - previousTimestamp) / 1_000, 0.05)
        : 1 / 60;
      previousTimestamp = timestamp;
      const blend = 1 - Math.exp(-WHEEL_SCROLL_RESPONSE * deltaSeconds);
      renderedScroll += (targetScroll - renderedScroll) * blend;

      if (Math.abs(targetScroll - renderedScroll) < 0.35) {
        scroller.scrollTop = targetScroll;
        renderedScroll = targetScroll;
        animationFrame = 0;
        previousTimestamp = 0;
        return;
      }

      scroller.scrollTop = renderedScroll;
      animationFrame = window.requestAnimationFrame(animateScroll);
    };

    const handleWheel = (event: WheelEvent) => {
      if (event.ctrlKey || Math.abs(event.deltaX) > Math.abs(event.deltaY)) return;

      const maximumScroll = Math.max(0, scroller.scrollHeight - scroller.clientHeight);
      if (maximumScroll <= 0) return;
      const modeMultiplier = event.deltaMode === 1
        ? 16
        : event.deltaMode === 2
          ? scroller.clientHeight
          : 1;
      const currentTarget = animationFrame ? targetScroll : scroller.scrollTop;
      const nextTarget = Math.max(0, Math.min(maximumScroll, currentTarget + event.deltaY * modeMultiplier));
      event.preventDefault();
      if (nextTarget === currentTarget) return;

      targetScroll = nextTarget;
      if (!animationFrame) {
        renderedScroll = scroller.scrollTop;
        previousTimestamp = 0;
        animationFrame = window.requestAnimationFrame(animateScroll);
      }
    };

    const syncNativeScroll = () => {
      if (!animationFrame) {
        targetScroll = scroller.scrollTop;
        renderedScroll = scroller.scrollTop;
      }
    };
    const handleResize = () => {
      const maximumScroll = Math.max(0, scroller.scrollHeight - scroller.clientHeight);
      targetScroll = Math.min(targetScroll, maximumScroll);
      renderedScroll = Math.min(renderedScroll, maximumScroll);
    };
    const handleKeyboard = (event: KeyboardEvent) => {
      if (['ArrowUp', 'ArrowDown', 'PageUp', 'PageDown', 'Home', 'End', ' '].includes(event.key)) {
        stopAnimation();
      }
    };

    scroller.addEventListener('wheel', handleWheel, { passive: false });
    scroller.addEventListener('scroll', syncNativeScroll, { passive: true });
    scroller.addEventListener('pointerdown', stopAnimation, { passive: true });
    scroller.addEventListener('touchstart', stopAnimation, { passive: true });
    window.addEventListener('keydown', handleKeyboard);
    window.addEventListener('resize', handleResize);

    return () => {
      stopAnimation();
      scroller.removeEventListener('wheel', handleWheel);
      scroller.removeEventListener('scroll', syncNativeScroll);
      scroller.removeEventListener('pointerdown', stopAnimation);
      scroller.removeEventListener('touchstart', stopAnimation);
      window.removeEventListener('keydown', handleKeyboard);
      window.removeEventListener('resize', handleResize);
    };
  }, []);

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
  const submitDisabled = bootstrapBusy || isSubmitting || retryAfter > 0 || !isOnline;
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
      ref={pageRef}
      className={styles.page}
      data-auth-scroll
      data-color-mode={colorMode}
      data-language="ru"
      lang="ru"
    >
      <div className={styles.artwork} aria-hidden="true">
        <QualityTarget3D colorMode={colorMode} onCenterClick={toggleColorMode} />
      </div>

      <div className={styles.visualIndex} aria-hidden="true">
        <span className={activeVisualStory === 0 ? styles.indexItemActive : undefined}><i />{copy.index[0]}</span>
        <span className={activeVisualStory === 1 ? styles.indexItemActive : undefined}><i />{copy.index[1]}</span>
        <span className={activeVisualStory === 2 ? styles.indexItemActive : undefined}><i />{copy.index[2]}</span>
      </div>

      <aside className={styles.visualPanel} data-quality-landing aria-label="Legion — QA Agent Platform">
        <div className={styles.visualChrome}>
          <div className={styles.visualNav}>
            <div className={styles.brand}>
              <span className={styles.brandMark} aria-hidden="true"><PlatformMark /></span>
              <span className={styles.brandText}>
                <strong>QA Agent Platform: Legion</strong>
                <small>{copy.brandCaption}</small>
              </span>
            </div>

          </div>

          <div className={`${styles.hudCorner} ${styles.hudTop}`} aria-hidden="true" />
          <div className={`${styles.hudCorner} ${styles.hudBottom}`} aria-hidden="true" />

          <div className={styles.hoverHint} aria-hidden="true">{copy.hoverHint}</div>

          <div className={styles.visualFooter}>
            <div className={styles.hudReadout} aria-hidden="true">
              <span>{copy.hud[0]}</span>
              <span>{copy.hud[1]}</span>
              <span>{copy.hud[2]}</span>
            </div>
          </div>

        </div>

        <div className={styles.landingTrack}>
          <section className={`${styles.storySection} ${styles.heroSection}`} data-visual-story>
            <div className={`${styles.storyCopy} ${styles.storyCopyRight} ${styles.heroCopy}`}>
              <span className={styles.storyNumber}>{copy.stories[0].number}</span>
              <h2>{copy.stories[0].title}</h2>
              <p>{copy.stories[0].description}</p>
            </div>
          </section>

          <section className={styles.storySection} data-visual-story>
            <div className={`${styles.storyCopy} ${styles.storyCopyLeft}`}>
              <span className={styles.storyNumber}>{copy.stories[1].number}</span>
              <h3>{copy.stories[1].title}</h3>
              <p>{copy.stories[1].description}</p>
              <div className={styles.storyFacts}>
                <span><strong>{copy.stories[1].facts[0].value}</strong> {copy.stories[1].facts[0].label}</span>
                <span><strong>{copy.stories[1].facts[1].value}</strong> {copy.stories[1].facts[1].label}</span>
              </div>
            </div>
          </section>

          <section className={styles.storySection} data-visual-story>
            <div className={`${styles.storyCopy} ${styles.storyCopyRight}`}>
              <span className={styles.storyNumber}>{copy.stories[2].number}</span>
              <h3>{copy.stories[2].title}</h3>
              <p>{copy.stories[2].description}</p>
              <div className={styles.storyFacts}>
                <span><strong>{copy.stories[2].facts[0].value}</strong> {copy.stories[2].facts[0].label}</span>
                <span><strong>{copy.stories[2].facts[1].value}</strong> {copy.stories[2].facts[1].label}</span>
              </div>
            </div>
          </section>
        </div>
      </aside>

      <main className={styles.formPanel}>
        <div className={styles.displayControls}>
          <button
            className={styles.displayToggle}
            type="button"
            data-button-height="auto"
            onClick={toggleColorMode}
            aria-label={colorMode === 'dark' ? copy.themeToLight : copy.themeToDark}
            aria-pressed={colorMode === 'dark'}
            title={colorMode === 'dark' ? copy.themeToLight : copy.themeToDark}
          >
            {colorMode === 'dark' ? <Sun size={18} /> : <Moon size={18} />}
          </button>
        </div>

        <section ref={loginRef} className={styles.login} aria-labelledby="login-title">
          <div className={styles.mobileBrand}>
            <span className={styles.brandMark} aria-hidden="true"><PlatformMark /></span>
            <span>Legion</span>
          </div>

          <header className={styles.loginHeader}>
            <h1 id="login-title">{copy.welcomeTitle}</h1>
            <p>{copy.welcomeDescription}</p>
          </header>

          {statusMessage && (
            <div className={styles.notice} role="status">{statusMessage}</div>
          )}
          {formError && (
            <div id="login-error" className={styles.errorNotice} role="alert">{copy.errors[formError]}</div>
          )}

          <form className={styles.form} onSubmit={handleSubmit} noValidate>
            <div className={styles.field}>
              <label className={styles.visuallyHidden} htmlFor="auth-username">{copy.usernameLabel}</label>
              <input
                id="auth-username"
                ref={usernameRef}
                name="username"
                type="text"
                value={username}
                onChange={(event) => {
                  setUsername(event.target.value);
                  if (fieldErrors.username) setFieldErrors((current) => ({ ...current, username: undefined }));
                  setFormError(null);
                }}
                autoComplete="username"
                autoCapitalize="none"
                spellCheck={false}
                inputMode="text"
                aria-invalid={Boolean(fieldErrors.username)}
                aria-describedby={fieldErrors.username ? 'auth-username-error' : undefined}
                disabled={bootstrapBusy || isSubmitting}
                placeholder={copy.usernamePlaceholder}
              />
              {fieldErrors.username && <span id="auth-username-error" className={styles.fieldError}>{copy.validation.username}</span>}
            </div>

            <div className={styles.field}>
              <label className={styles.visuallyHidden} htmlFor="auth-password">{copy.passwordLabel}</label>
              <div className={styles.passwordControl}>
                <input
                  id="auth-password"
                  ref={passwordRef}
                  name="password"
                  type={showPassword ? 'text' : 'password'}
                  value={password}
                  onChange={(event) => {
                    setPassword(event.target.value);
                    if (fieldErrors.password) setFieldErrors((current) => ({ ...current, password: undefined }));
                    setFormError(null);
                  }}
                  autoComplete="current-password"
                  aria-invalid={Boolean(fieldErrors.password)}
                  aria-describedby={fieldErrors.password ? 'auth-password-error' : undefined}
                  disabled={bootstrapBusy || isSubmitting}
                  placeholder={copy.passwordPlaceholder}
                />
                <button
                  className={styles.passwordToggle}
                  type="button"
                  data-button-height="auto"
                  onClick={() => setShowPassword((visible) => !visible)}
                  aria-label={showPassword ? copy.hidePassword : copy.showPassword}
                  aria-pressed={showPassword}
                  disabled={bootstrapBusy || isSubmitting}
                >
                  {showPassword ? <EyeOff size={19} /> : <Eye size={19} />}
                </button>
              </div>
              {fieldErrors.password && <span id="auth-password-error" className={styles.fieldError}>{copy.validation.password}</span>}
            </div>

            <button
              className={styles.loginButton}
              type="submit"
              data-button-height="auto"
              disabled={submitDisabled}
              aria-describedby={formError ? 'login-error' : undefined}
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
