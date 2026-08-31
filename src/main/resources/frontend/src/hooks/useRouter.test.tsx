import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
} from '@testing-library/react';
import {
  lazy,
  Suspense,
  type ComponentType,
} from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import {
  RouterProvider,
  useNavigationBlocker,
  useRouter,
  type NavigationBlocker,
  type NavigationPreparation,
} from './useRouter';

const deferred = () => {
  let resolve!: () => void;
  const promise = new Promise<void>((next) => {
    resolve = next;
  });
  return { promise, resolve };
};

const RouterHarness = () => {
  const {
    pathname,
    pendingPathname,
    isNavigationPending,
    navigate,
  } = useRouter();
  return (
    <>
      <output data-testid="visible-page">{pathname}</output>
      <output data-testid="pending-page">{pendingPathname ?? ''}</output>
      <output data-testid="pending-state">
        {isNavigationPending ? 'pending' : 'ready'}
      </output>
      <button type="button" onClick={() => navigate('/target')}>Target</button>
      <button type="button" onClick={() => navigate('/first')}>First</button>
      <button type="button" onClick={() => navigate('/second')}>Second</button>
    </>
  );
};

const GuardedRouterHarness = ({ blocker }: { blocker: NavigationBlocker }) => {
  useNavigationBlocker(blocker);
  return <RouterHarness />;
};

const renderRouter = (prepareNavigation?: NavigationPreparation) => render(
  <RouterProvider prepareNavigation={prepareNavigation}>
    <RouterHarness />
  </RouterProvider>,
);

const SuspenseRouterHarness = ({ Target }: { Target: ComponentType }) => {
  const { navigate, pathname } = useRouter();
  return (
    <>
      <button type="button" onClick={() => navigate('/target')}>Target</button>
      <Suspense fallback={<output data-testid="route-fallback">loading</output>}>
        {pathname === '/target'
          ? <Target />
          : <output data-testid="current-content">current</output>}
      </Suspense>
    </>
  );
};

const InternalLinkHarness = () => {
  const { pathname, search } = useRouter();
  return (
    <>
      <output data-testid="link-location">{pathname}{search}</output>
      <a href="/ai-agent-testing/push-quality/run-1/rows/row-1/next">
        Open row
      </a>
    </>
  );
};

const PushQualitySectionLinksHarness = () => {
  const { pathname, search } = useRouter();
  return (
    <>
      <output data-testid="section-location">{pathname}{search}</output>
      <div data-push-quality-navigation-row="true">
        <a
          role="tab"
          href="/ai-agent-testing/push-quality?projectId=project-1"
        >
          Overview
        </a>
        <a
          role="tab"
          href="/ai-agent-testing/push-quality/audits?projectId=project-1"
        >
          Audits
        </a>
        <a
          role="tab"
          href="/ai-agent-testing/push-quality/profiles?projectId=project-1"
        >
          Profiles
        </a>
      </div>
    </>
  );
};

describe('RouterProvider prepared navigation', () => {
  beforeEach(() => {
    window.history.replaceState({}, '', '/current?mode=stable');
  });

  it('keeps the current route visible until target preparation completes', async () => {
    const preparation = deferred();
    const prepareNavigation = vi.fn(() => preparation.promise);
    renderRouter(prepareNavigation);

    fireEvent.click(screen.getByRole('button', { name: 'Target' }));

    expect(screen.getByTestId('visible-page').textContent).toBe('/current');
    expect(screen.getByTestId('pending-page').textContent).toBe('/target');
    expect(screen.getByTestId('pending-state').textContent).toBe('pending');
    expect(window.location.pathname).toBe('/current');
    expect(prepareNavigation).toHaveBeenCalledWith({
      fromPathname: '/current',
      fromSearch: '?mode=stable',
      replace: false,
      target: '/target',
    });

    await act(async () => preparation.resolve());

    await waitFor(() => {
      expect(screen.getByTestId('visible-page').textContent).toBe('/target');
    });
    expect(screen.getByTestId('pending-page').textContent).toBe('');
    expect(screen.getByTestId('pending-state').textContent).toBe('ready');
    expect(window.location.pathname).toBe('/target');
  });

  it('commits the prepared lazy page and browser URL in the same visible frame', async () => {
    let resolveModule!: (module: { default: ComponentType }) => void;
    const modulePromise = new Promise<{ default: ComponentType }>((resolve) => {
      resolveModule = resolve;
    });
    const LazyTarget = lazy(() => modulePromise);
    const observations: Array<{
      currentVisible: boolean;
      fallbackVisible: boolean;
      pathname: string;
      targetVisible: boolean;
    }> = [];
    const observer = new MutationObserver(() => {
      observations.push({
        currentVisible: screen.queryByTestId('current-content') !== null,
        fallbackVisible: screen.queryByTestId('route-fallback') !== null,
        pathname: window.location.pathname,
        targetVisible: screen.queryByTestId('target-content') !== null,
      });
    });

    render(
      <RouterProvider prepareNavigation={() => modulePromise.then(() => undefined)}>
        <SuspenseRouterHarness Target={LazyTarget} />
      </RouterProvider>,
    );
    observer.observe(document.body, { childList: true, subtree: true });

    fireEvent.click(screen.getByRole('button', { name: 'Target' }));
    expect(window.location.pathname).toBe('/current');
    expect(screen.getByTestId('current-content')).toBeTruthy();

    await act(async () => resolveModule({
      default: () => <output data-testid="target-content">target</output>,
    }));
    await waitFor(() => expect(screen.getByTestId('target-content')).toBeTruthy());
    await act(async () => Promise.resolve());
    observer.disconnect();

    expect(window.location.pathname).toBe('/target');
    expect(screen.queryByTestId('route-fallback')).toBeNull();
    expect(observations).not.toContainEqual(expect.objectContaining({
      currentVisible: true,
      pathname: '/target',
    }));
    expect(observations).not.toContainEqual(expect.objectContaining({
      fallbackVisible: true,
    }));
  });

  it('commits only the latest target when navigation changes during preparation', async () => {
    const first = deferred();
    const second = deferred();
    const prepareNavigation = vi.fn(({ target }: { target: string }) => (
      target === '/first' ? first.promise : second.promise
    ));
    renderRouter(prepareNavigation);

    fireEvent.click(screen.getByRole('button', { name: 'First' }));
    fireEvent.click(screen.getByRole('button', { name: 'Second' }));
    expect(screen.getByTestId('pending-page').textContent).toBe('/second');

    await act(async () => first.resolve());
    expect(window.location.pathname).toBe('/current');

    await act(async () => second.resolve());
    await waitFor(() => expect(window.location.pathname).toBe('/second'));
    expect(screen.getByTestId('visible-page').textContent).toBe('/second');
  });

  it('still reaches the target error state when preparation fails', async () => {
    const warning = vi.spyOn(console, 'warn').mockImplementation(() => undefined);
    renderRouter(() => Promise.reject(new Error('offline')));

    fireEvent.click(screen.getByRole('button', { name: 'Target' }));

    await waitFor(() => expect(window.location.pathname).toBe('/target'));
    expect(warning).toHaveBeenCalledOnce();
    warning.mockRestore();
  });

  it('keeps the current route visible when a registered blocker rejects navigation', async () => {
    const blocker = vi.fn(() => false);
    render(
      <RouterProvider>
        <GuardedRouterHarness blocker={blocker} />
      </RouterProvider>,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Target' }));

    await waitFor(() => expect(blocker).toHaveBeenCalledWith({
      fromPathname: '/current',
      fromSearch: '?mode=stable',
      replace: false,
      target: '/target',
    }));
    expect(window.location.pathname).toBe('/current');
    expect(screen.getByTestId('visible-page').textContent).toBe('/current');
    expect(screen.getByTestId('pending-state').textContent).toBe('ready');
  });

  it('restores the current URL when a blocker rejects Back or Forward navigation', async () => {
    const blocker = vi.fn(() => false);
    render(
      <RouterProvider>
        <GuardedRouterHarness blocker={blocker} />
      </RouterProvider>,
    );

    act(() => {
      window.history.pushState({}, '', '/target?from=history');
      window.dispatchEvent(new PopStateEvent('popstate'));
    });

    await waitFor(() => expect(blocker).toHaveBeenCalledWith({
      fromPathname: '/current',
      fromSearch: '?mode=stable',
      replace: true,
      target: '/target?from=history',
    }));
    await waitFor(() => expect(window.location.pathname).toBe('/current'));
    expect(window.location.search).toBe('?mode=stable');
    expect(screen.getByTestId('visible-page').textContent).toBe('/current');
  });

  it('routes internal Push Quality table links without a document reload', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/audits?projectId=project-1',
    );
    const prepareNavigation = vi.fn(() => Promise.resolve());
    render(
      <RouterProvider prepareNavigation={prepareNavigation}>
        <InternalLinkHarness />
      </RouterProvider>,
    );

    fireEvent.click(screen.getByRole('link', { name: 'Open row' }));

    await waitFor(() => expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next',
    ));
    expect(window.location.search).toBe('?projectId=project-1');
    expect(screen.getByTestId('link-location').textContent).toBe(
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next?projectId=project-1',
    );
    expect(prepareNavigation).toHaveBeenCalledOnce();
  });

  it('prepares a Push Quality link on intent and reuses that work on click', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/audits?projectId=project-1',
    );
    const preparation = deferred();
    const prepareNavigation = vi.fn(() => preparation.promise);
    render(
      <RouterProvider prepareNavigation={prepareNavigation}>
        <InternalLinkHarness />
      </RouterProvider>,
    );
    const link = screen.getByRole('link', { name: 'Open row' });

    fireEvent.pointerOver(link);

    await waitFor(() => expect(prepareNavigation).toHaveBeenCalledOnce());
    expect(screen.getByTestId('link-location').textContent).toBe(
      '/ai-agent-testing/push-quality/audits?projectId=project-1',
    );

    fireEvent.click(link);
    expect(prepareNavigation).toHaveBeenCalledOnce();
    expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/audits',
    );

    await act(async () => preparation.resolve());
    await waitFor(() => expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next',
    ));
  });

  it('prepares focused Push Quality links for keyboard navigation', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality/audits?projectId=project-1',
    );
    const prepareNavigation = vi.fn(() => Promise.resolve());
    render(
      <RouterProvider prepareNavigation={prepareNavigation}>
        <InternalLinkHarness />
      </RouterProvider>,
    );

    fireEvent.focusIn(screen.getByRole('link', { name: 'Open row' }));

    await waitFor(() => expect(prepareNavigation).toHaveBeenCalledOnce());
    expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/audits',
    );
  });

  it('prewarms sibling Push Quality sections and reuses them on navigation', async () => {
    window.history.replaceState(
      {},
      '',
      '/ai-agent-testing/push-quality?projectId=project-1',
    );
    const prepareNavigation = vi.fn(() => Promise.resolve());
    render(
      <RouterProvider prepareNavigation={prepareNavigation}>
        <PushQualitySectionLinksHarness />
      </RouterProvider>,
    );

    await waitFor(() => expect(prepareNavigation).toHaveBeenCalledTimes(2));
    expect(prepareNavigation.mock.calls.map(([request]) => request.target)).toEqual(
      expect.arrayContaining([
        '/ai-agent-testing/push-quality/audits?projectId=project-1',
        '/ai-agent-testing/push-quality/profiles?projectId=project-1',
      ]),
    );

    fireEvent.click(screen.getByRole('tab', { name: 'Profiles' }));

    await waitFor(() => expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/profiles',
    ));
    expect(prepareNavigation.mock.calls.filter(
      ([request]) => request.target
        === '/ai-agent-testing/push-quality/profiles?projectId=project-1',
    )).toHaveLength(1);
  });

  it('keeps current content visible while Back or Forward target is prepared', async () => {
    const preparation = deferred();
    const prepareNavigation = vi.fn(() => preparation.promise);
    renderRouter(prepareNavigation);

    act(() => {
      window.history.pushState({}, '', '/target?from=history');
      window.dispatchEvent(new PopStateEvent('popstate'));
    });

    expect(window.location.pathname).toBe('/target');
    expect(screen.getByTestId('visible-page').textContent).toBe('/current');
    expect(screen.getByTestId('pending-page').textContent).toBe('/target');
    expect(screen.getByTestId('pending-state').textContent).toBe('pending');
    expect(prepareNavigation).toHaveBeenCalledWith({
      fromPathname: '/current',
      fromSearch: '?mode=stable',
      replace: true,
      target: '/target?from=history',
    });

    await act(async () => preparation.resolve());
    await waitFor(() => {
      expect(screen.getByTestId('visible-page').textContent).toBe('/target');
    });
    expect(screen.getByTestId('pending-state').textContent).toBe('ready');
  });

  it('leaves modified internal link clicks to the browser', () => {
    const prepareNavigation = vi.fn(() => Promise.resolve());
    render(
      <RouterProvider prepareNavigation={prepareNavigation}>
        <InternalLinkHarness />
      </RouterProvider>,
    );

    const link = screen.getByRole('link', { name: 'Open row' });
    link.addEventListener('click', (event) => event.preventDefault(), { once: true });
    fireEvent.click(link, {
      ctrlKey: true,
    });

    expect(prepareNavigation).not.toHaveBeenCalled();
    expect(window.location.pathname).toBe('/current');
  });
});
