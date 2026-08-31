import {
  afterEach,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest';
import {
  clearRouteModuleRecoveryForTests,
  isStaleRouteModuleError,
  recoverStaleRouteModule,
} from './routeModuleRecovery';

describe('routeModuleRecovery', () => {
  beforeEach(() => {
    clearRouteModuleRecoveryForTests();
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-08-24T08:00:00.000Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('recognizes stale Vite route assets without swallowing normal errors', () => {
    expect(isStaleRouteModuleError(new TypeError(
      'Failed to fetch dynamically imported module: /assets/PushQualityPage-old.js',
    ))).toBe(true);
    expect(isStaleRouteModuleError(new Error(
      'Unable to preload CSS for /assets/PushQualityPage-old.css',
    ))).toBe(true);
    expect(isStaleRouteModuleError(new Error('API request failed'))).toBe(false);
  });

  it('performs one guarded document navigation to the intended route', () => {
    const navigate = vi.fn();
    const error = new TypeError(
      'Failed to fetch dynamically imported module: /assets/PushQualityPage-old.js',
    );
    const target = '/ai-agent-testing/push-quality/audits?projectId=project-1';

    expect(recoverStaleRouteModule(error, target, navigate)).toBe(true);
    expect(navigate).toHaveBeenCalledWith(target);

    expect(recoverStaleRouteModule(error, target, navigate)).toBe(false);
    expect(navigate).toHaveBeenCalledOnce();

    vi.advanceTimersByTime(15_001);
    expect(recoverStaleRouteModule(error, target, navigate)).toBe(true);
    expect(navigate).toHaveBeenCalledTimes(2);
  });
});
