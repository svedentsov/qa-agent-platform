import type {
  PushProfileDraft as PushProfileDraftResource,
  PushProfileFamilySummary,
  PushProfileForm,
  PushProfilePresetCode,
  PushSemanticTaskType,
} from './pushQualityApiContract.generated';
import {
  createDefaultPushProfileDraft,
  type PushProfileCatalogItem,
  type PushProfileCheckId,
  type PushProfileDraft,
  type PushProfilePresetId,
} from './pushProfileBuilderModel';

const CHECK_TO_API = {
  claims: 'CLAIMS',
  language: 'LANGUAGE',
  tone: 'TONE',
  verification: 'VERIFICATION',
  remediation: 'REMEDIATION',
} as const;

const CHECK_TO_TASK: Record<PushProfileCheckId, PushSemanticTaskType> = {
  claims: 'CLAIM_EXTRACT',
  language: 'LANGUAGE_RELATION_EVALUATE',
  tone: 'TONE_SAFETY_CLASSIFY',
  verification: 'FINDING_VERIFY',
  remediation: 'REMEDIATION_PLAN',
};

export const pushProfileCheckTaskToApi = (
  checkId: PushProfileCheckId,
): PushSemanticTaskType => CHECK_TO_TASK[checkId];

const PRESET_TO_API: Record<PushProfilePresetId, PushProfilePresetCode> = {
  recommended: 'RECOMMENDED',
  promo: 'PROMO',
  service: 'SERVICE',
  winback: 'WINBACK',
};

const CAMPAIGN_TO_API: Record<string, string> = {
  'Промо': 'PROMO',
  'Возврат пользователя': 'WINBACK',
  'Сервисное': 'SERVICE',
};

const CAMPAIGN_FROM_API: Record<string, string> = Object.fromEntries(
  Object.entries(CAMPAIGN_TO_API).map(([label, code]) => [code, label]),
);

const LOCALE_TO_API: Record<string, string> = {
  'Русский': 'ru-RU',
  'Казахский': 'kk-KZ',
  'Английский': 'en-US',
};

const LOCALE_FROM_API: Record<string, string> = Object.fromEntries(
  Object.entries(LOCALE_TO_API).map(([label, code]) => [code, label]),
);

const PLATFORM_TO_API: Record<string, string> = {
  Android: 'ANDROID',
  iOS: 'IOS',
  Web: 'WEB',
};

const PLATFORM_FROM_API: Record<string, string> = Object.fromEntries(
  Object.entries(PLATFORM_TO_API).map(([label, code]) => [code, label]),
);

const PROVIDER_TO_API: Record<string, string> = {
  FCM: 'FCM',
  APNS: 'APNS',
  'Huawei Push Kit': 'HUAWEI',
};

const PROVIDER_FROM_API: Record<string, string> = Object.fromEntries(
  Object.entries(PROVIDER_TO_API).map(([label, code]) => [code, label]),
);

const mapValues = (
  values: string[],
  mapping: Record<string, string>,
): string[] => values.map((value) => mapping[value] ?? value);

export const pushProfilePresetToApi = (
  presetId: PushProfilePresetId,
): PushProfilePresetCode => PRESET_TO_API[presetId];

export const pushProfileDraftToApi = (
  draft: PushProfileDraft,
): PushProfileForm => {
  const checkStrictness = {} as PushProfileForm['checkStrictness'];
  const weights = {} as PushProfileForm['decision']['weights'];
  (Object.keys(CHECK_TO_API) as PushProfileCheckId[]).forEach((checkId) => {
    const apiCheck = CHECK_TO_API[checkId];
    checkStrictness[apiCheck] = draft.checkStrictness[checkId].toUpperCase() as (
      PushProfileForm['checkStrictness'][typeof apiCheck]
    );
    weights[apiCheck] = draft.weights[checkId];
  });
  return {
    schemaVersion: 'push-profile-builder-form-v1',
    name: draft.name,
    description: draft.description,
    presetCode: pushProfilePresetToApi(draft.presetId),
    scope: {
      campaignTypes: mapValues(draft.campaignTypes, CAMPAIGN_TO_API),
      locales: mapValues(draft.locales, LOCALE_TO_API),
      platforms: mapValues(draft.platforms, PLATFORM_TO_API),
      providers: mapValues(draft.providers, PROVIDER_TO_API),
    },
    allowances: {
      emojiAllowed: draft.emojiAllowed,
      discountsAllowed: draft.discountsAllowed,
      freeDeliveryAllowed: draft.freeDeliveryAllowed,
      limitedUrgencyAllowed: draft.limitedUrgencyAllowed,
    },
    checkStrictness,
    decision: {
      weights,
      rowThreshold: draft.rowThreshold,
      batchThreshold: draft.batchThreshold,
      reaction: draft.reaction.toUpperCase() as PushProfileForm['decision']['reaction'],
      aiMode: draft.aiMode.toUpperCase() as PushProfileForm['decision']['aiMode'],
    },
  };
};

export const pushProfileDraftFromApi = (
  resource: PushProfileDraftResource,
  currentPrompts?: PushProfileDraft['prompts'],
): PushProfileDraft => {
  const base = createDefaultPushProfileDraft();
  const checkStrictness = { ...base.checkStrictness };
  const weights = { ...base.weights };
  (Object.keys(CHECK_TO_API) as PushProfileCheckId[]).forEach((checkId) => {
    const apiCheck = CHECK_TO_API[checkId];
    checkStrictness[checkId] = resource.form.checkStrictness[apiCheck]
      .toLowerCase() as PushProfileDraft['checkStrictness'][typeof checkId];
    weights[checkId] = resource.form.decision.weights[apiCheck];
  });
  return {
    ...base,
    name: resource.form.name,
    description: resource.form.description,
    presetId: resource.form.presetCode.toLowerCase() as PushProfilePresetId,
    campaignTypes: mapValues(
      resource.form.scope.campaignTypes,
      CAMPAIGN_FROM_API,
    ),
    locales: mapValues(resource.form.scope.locales, LOCALE_FROM_API),
    platforms: mapValues(resource.form.scope.platforms, PLATFORM_FROM_API),
    providers: mapValues(resource.form.scope.providers, PROVIDER_FROM_API),
    checkStrictness,
    prompts: currentPrompts ?? base.prompts,
    weights,
    rowThreshold: resource.form.decision.rowThreshold,
    batchThreshold: resource.form.decision.batchThreshold,
    reaction: resource.form.decision.reaction
      .toLowerCase() as PushProfileDraft['reaction'],
    aiMode: resource.form.decision.aiMode
      .toLowerCase() as PushProfileDraft['aiMode'],
    emojiAllowed: resource.form.allowances.emojiAllowed,
    discountsAllowed: resource.form.allowances.discountsAllowed,
    freeDeliveryAllowed: resource.form.allowances.freeDeliveryAllowed,
    limitedUrgencyAllowed: resource.form.allowances.limitedUrgencyAllowed,
  };
};

export const pushProfileFamilyFromApi = (
  family: PushProfileFamilySummary,
): PushProfileCatalogItem => ({
  familyId: family.familyId,
  draftId: family.draftId,
  name: family.name,
  description: family.description || 'Описание пока не заполнено.',
  status: family.status,
  version: family.publishedVersion,
  campaignTypes: [],
  locales: [],
  isDefault: family.defaultProfile,
  calibrationLabel: family.calibrationLabel,
  updatedAt: new Date(family.updatedAt).toLocaleString('ru-RU', {
    day: '2-digit',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  }),
  updatedBy: family.updatedBy,
  auditCount: family.auditCount,
});
