import type { UserProfile } from '../../state/useUserStore';
import { hasRole } from '../iam/permissions/permissionSelectors';
import type { PushEvaluatorQualityCapabilitiesV1 } from './pushEvaluatorQualityApiContract.generated';
import type { PushEvaluatorQualityClient } from './pushEvaluatorQualityClient';
import {
  isPushEvaluatorQualityFixtureScenario,
  type PushEvaluatorQualityFixtureScenario,
} from './pushEvaluatorQualityContractFixtures';
import { ContractFixtureClient } from './pushEvaluatorQualityFixtureClient';
import { HttpPushEvaluatorQualityClient } from './pushEvaluatorQualityHttpClient';

export const PUSH_EVALUATOR_QUALITY_EARLY_UI_FLAG =
  'pushEvaluatorQualityEarlyUi' as const;

export type PushEvaluatorQualityServerCapability = PushEvaluatorQualityCapabilitiesV1;

export interface PushEvaluatorQualityRuntime {
  earlyUiEnabled: boolean;
  fixtureMode: boolean;
  fixtureScenario: PushEvaluatorQualityFixtureScenario;
  source: 'LOCAL_TEST' | 'SERVER_CAPABILITY' | 'DISABLED';
  capabilities: PushEvaluatorQualityServerCapability | null;
}

export interface PushEvaluatorQualityRuntimeEnvironment {
  mode: string;
  dev: boolean;
}

const currentEnvironment = (): PushEvaluatorQualityRuntimeEnvironment => ({
  mode: import.meta.env.MODE,
  dev: import.meta.env.DEV,
});

export const isPushEvaluatorQualityLocallyTrustedBuild = (
  user: UserProfile | null | undefined,
  environment: PushEvaluatorQualityRuntimeEnvironment = currentEnvironment(),
): boolean => (
  environment.mode === 'test'
  || (environment.dev && hasRole(user, 'ADMIN'))
);

/**
 * Query parameters can select a fixture state only after this independent
 * authorization decision. A production URL can never turn fixture mode on.
 */
export const resolvePushEvaluatorQualityRuntime = (
  user: UserProfile | null | undefined,
  search: string,
  serverCapability?: PushEvaluatorQualityServerCapability,
  environment: PushEvaluatorQualityRuntimeEnvironment = currentEnvironment(),
): PushEvaluatorQualityRuntime => {
  const local = isPushEvaluatorQualityLocallyTrustedBuild(user, environment);
  const serverEnabled = serverCapability?.earlyUiEnabled === true;
  const earlyUiEnabled = local || serverEnabled;
  const requested = new URLSearchParams(search).get('fixtureScenario');
  const requestedFixtureScenario = isPushEvaluatorQualityFixtureScenario(requested)
    ? requested
    : null;
  const fixtureMode = earlyUiEnabled
    && requestedFixtureScenario !== null
    && (local || serverCapability?.fixtureModeAllowed === true);
  return {
    earlyUiEnabled,
    fixtureMode,
    fixtureScenario: fixtureMode ? requestedFixtureScenario : 'normal-pair',
    source: !earlyUiEnabled
      ? 'DISABLED'
      : local
        ? 'LOCAL_TEST'
        : 'SERVER_CAPABILITY',
    capabilities: serverCapability ?? null,
  };
};

export const createPushEvaluatorQualityClient = (
  runtime: PushEvaluatorQualityRuntime,
): PushEvaluatorQualityClient => runtime.fixtureMode
  ? new ContractFixtureClient(runtime.fixtureScenario)
  : new HttpPushEvaluatorQualityClient();
