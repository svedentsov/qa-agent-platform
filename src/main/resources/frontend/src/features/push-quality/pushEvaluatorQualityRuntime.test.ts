import { describe, expect, it } from 'vitest';
import type { UserProfile } from '../../state/useUserStore';
import type { PushEvaluatorQualityCapabilitiesV1 } from './pushEvaluatorQualityApiContract.generated';
import { resolvePushEvaluatorQualityRuntime } from './pushEvaluatorQualityRuntime';

const production = { mode: 'production', dev: false } as const;

const user: UserProfile = {
  id: 'qa-lead',
  name: 'QA Lead',
  email: 'qa@example.invalid',
  initials: 'QA',
  roles: ['ADMIN'],
};

const capability = (
  overrides: Partial<PushEvaluatorQualityCapabilitiesV1> = {},
): PushEvaluatorQualityCapabilitiesV1 => ({
  canViewOracleRows: true,
  canCreateComparison: true,
  canCancelOrRetry: true,
  canDecide: true,
  canOverride: false,
  canPinBaseline: true,
  canAnnotate: true,
  canAdjudicate: true,
  canCurateGolden: true,
  earlyUiEnabled: true,
  fixtureModeAllowed: true,
  readModelEnabled: true,
  commandsEnabled: true,
  canonicalRoutesEnabled: true,
  reasonCodes: [],
  ...overrides,
});

describe('push evaluator quality runtime gate', () => {
  it('does not let a production query parameter enable the early UI or fixtures', () => {
    const runtime = resolvePushEvaluatorQualityRuntime(
      user,
      '?fixtureScenario=regression',
      undefined,
      production,
    );

    expect(runtime).toMatchObject({
      earlyUiEnabled: false,
      fixtureMode: false,
      fixtureScenario: 'normal-pair',
      source: 'DISABLED',
    });
  });

  it('keeps fixtures off when the server enables only the production UI', () => {
    const runtime = resolvePushEvaluatorQualityRuntime(
      user,
      '?fixtureScenario=regression',
      capability({ fixtureModeAllowed: false }),
      production,
    );

    expect(runtime.earlyUiEnabled).toBe(true);
    expect(runtime.fixtureMode).toBe(false);
    expect(runtime.fixtureScenario).toBe('normal-pair');
    expect(runtime.source).toBe('SERVER_CAPABILITY');
  });

  it('accepts a stable fixture deep link only with server authorization', () => {
    const runtime = resolvePushEvaluatorQualityRuntime(
      user,
      '?fixtureScenario=regression',
      capability(),
      production,
    );

    expect(runtime.fixtureMode).toBe(true);
    expect(runtime.fixtureScenario).toBe('regression');
  });

  it('uses the real read model when fixtures are allowed but not requested', () => {
    const runtime = resolvePushEvaluatorQualityRuntime(
      user,
      '?projectId=project-1',
      capability({ commandsEnabled: false }),
      production,
    );

    expect(runtime).toMatchObject({
      earlyUiEnabled: true,
      fixtureMode: false,
      fixtureScenario: 'normal-pair',
      source: 'SERVER_CAPABILITY',
    });
  });

  it('allows an admin to use the isolated local development harness', () => {
    const runtime = resolvePushEvaluatorQualityRuntime(
      user,
      '?fixtureScenario=technical-blocked',
      undefined,
      { mode: 'development', dev: true },
    );

    expect(runtime).toMatchObject({
      earlyUiEnabled: true,
      fixtureMode: true,
      fixtureScenario: 'technical-blocked',
      source: 'LOCAL_TEST',
    });
  });
});
