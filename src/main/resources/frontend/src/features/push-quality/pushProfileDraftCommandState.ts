import type { PushProfileForm as GeneratedPushProfileForm, PushProfileDraft } from './pushProfileApi';
import type { PushProfileFormV2 } from './pushProfileScoreFormula';

export type DraftNotice = { intent: 'success' | 'warning'; message: string };
export type DraftSaveTransportState = 'SAVED' | 'QUEUED' | 'SAVING' | 'ERROR' | 'CONFLICT';
export type FormUpdater = (update: (current: PushProfileFormV2) => PushProfileFormV2) => void;

export type DraftChangeReview = {
  draftId: string;
  revision: number;
  etag: string;
  form: GeneratedPushProfileForm;
  configFingerprint: string | null;
  baseProfileId: string | null;
  baseProfileVersion: number | null;
  validateIdempotencyKey: string;
  publishIdempotencyKey: string;
  publishEtag?: string;
};

export type DraftBaseProvenance = {
  baseProfileId?: string | null;
  baseProfileVersion?: number | null;
};

export const shouldAcknowledgePushProfileDraftSave = (input: {
  currentRevision: number;
  submittedRevision: number;
  currentFormIsSubmittedSnapshot: boolean;
}): boolean => input.currentRevision === input.submittedRevision
  && input.currentFormIsSubmittedSnapshot;

export const shouldIgnoreOlderPushProfileDraftEnvelope = (
  currentDraft: Pick<PushProfileDraft, 'id' | 'revision'> | null,
  incomingDraft: Pick<PushProfileDraft, 'id' | 'revision'>,
): boolean => currentDraft?.id === incomingDraft.id
  && currentDraft.revision > incomingDraft.revision;

export const draftSaveFailureState = (isConflict: boolean): DraftSaveTransportState => (
  isConflict ? 'CONFLICT' : 'ERROR'
);
