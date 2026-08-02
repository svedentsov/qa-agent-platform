import type {
  PushPersonalizationActionMetadata,
  PushPersonalizationExperimentPayload,
  PushUserContextPayload,
} from './types';

export const PUSH_PERSONALIZATION_DAY_MS = 24 * 60 * 60 * 1000;

export const createPushUserContextDraft = (): PushUserContextPayload => ({
  schemaVersion: 'push-user-context-v1',
  locale: 'ru-RU',
  segmentCodes: ['LOYAL_CUSTOMER'],
  interestCodes: ['GROCERY'],
  recentEventCodes: [],
  eligibilityCodes: ['MARKETING_ALLOWED'],
  numericFeatures: {},
  marketingSuppressed: false,
});

export const createPushActionDraft = (
): PushPersonalizationActionMetadata => ({
  schemaVersion: 'push-personalization-action-v1',
  locale: 'ru-RU',
  topicCodes: ['GROCERY'],
  audienceCodes: ['LOYAL_CUSTOMER'],
  requiredEligibilityCodes: ['MARKETING_ALLOWED'],
  numericContextWeights: {},
});

export const createPushExperimentDraft = (
  actionId = '00000000-0000-0000-0000-000000000000',
): PushPersonalizationExperimentPayload => ({
  schemaVersion: 'push-personalization-experiment-v1',
  experimentCode: 'PUSH_AB_HOLDOUT',
  name: 'Push A/B с контрольной группой без отправки',
  primaryOutcome: 'CONVERSION',
  minimumRelevanceScore: 50,
  startsAt: new Date().toISOString(),
  endsAt: new Date(
    Date.now() + 30 * PUSH_PERSONALIZATION_DAY_MS,
  ).toISOString(),
  arms: [
    {
      armCode: 'TREATMENT',
      actionId,
      noSend: false,
      allocationBasisPoints: 9000,
    },
    {
      armCode: 'HOLDOUT',
      actionId: null,
      noSend: true,
      allocationBasisPoints: 1000,
    },
  ],
});

export const parsePushPersonalizationDraft = <T,>(
  value: string,
  schema: string,
): T => {
  let parsed: T;
  try {
    parsed = JSON.parse(value) as T;
  } catch {
    throw new Error('JSON имеет некорректный синтаксис');
  }
  const version = (parsed as { schemaVersion?: unknown }).schemaVersion;
  if (version !== schema) {
    throw new Error(`Требуется schemaVersion ${schema}`);
  }
  return parsed;
};
