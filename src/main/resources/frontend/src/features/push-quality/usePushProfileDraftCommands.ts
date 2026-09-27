import { useQueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError } from '../../api';
import { confirmAction } from '@/components/confirmation/confirmAction';
import { useNavigationBlocker, useRouter } from '../../hooks/useRouter';
import {
  abandonPushProfileDraft,
  createPushProfileIdempotencyKey,
  getPushProfileDraft,
  publishPushProfileDraft,
  updatePushProfileDraft,
  validatePushProfileDraft,
  type PushProfileDraft,
  type PushProfileEnvelope,
  type PushProfileForm as GeneratedPushProfileForm,
} from './pushProfileApi';
import {
  PUSH_PROFILE_ROOT,
  pushProfileErrorMessage,
  pushProfileFamilyHref,
  pushProfileWithProject,
} from './pushProfileModel';
import { pushProfileKeys } from './pushProfileQueryKeys';
import type { PushProfileFormV2 } from './pushProfileScoreFormula';
import {
  draftSaveFailureState,
  shouldAcknowledgePushProfileDraftSave,
  shouldIgnoreOlderPushProfileDraftEnvelope,
  type DraftBaseProvenance,
  type DraftChangeReview,
  type DraftNotice,
  type DraftSaveTransportState,
  type FormUpdater,
} from './pushProfileDraftCommandState';

const PUSH_PROFILE_AUTOSAVE_DELAY_MS = 600;

type PushProfileDraftCommandsInput = {
  projectId: string;
  familyId: string;
  draftId: string;
  draftEnvelope: PushProfileEnvelope<PushProfileDraft> | undefined;
  canEditProfile: boolean;
  canPublish: boolean;
  normalizeForm: (
    form: GeneratedPushProfileForm | PushProfileFormV2,
  ) => PushProfileFormV2;
  errorsForForm: (form: PushProfileFormV2) => string[];
  resetParticipationDefaults: () => void;
};

type ApplyDraftEnvelopeOptions = { preserveLocalForm?: boolean };

export const usePushProfileDraftCommands = ({
  projectId,
  familyId,
  draftId,
  draftEnvelope,
  canEditProfile,
  canPublish,
  normalizeForm,
  errorsForForm,
  resetParticipationDefaults,
}: PushProfileDraftCommandsInput) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const [draft, setDraft] = useState<PushProfileDraft | null>(
    () => draftEnvelope?.resource ?? null,
  );
  const [etag, setEtag] = useState<string | null>(
    () => draftEnvelope?.etag ?? null,
  );
  const [form, setForm] = useState<PushProfileFormV2 | null>(
    () => draftEnvelope?.resource.form
      ? normalizeForm(draftEnvelope.resource.form)
      : null,
  );
  const [busy, setBusy] = useState<string | null>(null);
  const [notice, setNotice] = useState<DraftNotice | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [conflict, setConflict] = useState(false);
  const [changeReview, setChangeReview] = useState<DraftChangeReview | null>(null);
  const [changeReviewError, setChangeReviewError] = useState<string | null>(null);
  const pendingChangeReviewRef = useRef<DraftChangeReview | null>(null);
  const [saveTransportState, setSaveTransportState] = useState<DraftSaveTransportState>('SAVED');
  const formDirty = Boolean(
    form
    && draft
    && JSON.stringify(normalizeForm(form))
      !== JSON.stringify(normalizeForm(draft.form)),
  );
  const formRef = useRef(form);
  const draftRef = useRef(draft);
  const etagRef = useRef(etag);
  const formRevisionRef = useRef(0);
  const previousFormRef = useRef(form);
  const autosaveTimerRef = useRef<number | null>(null);
  const autosaveQueueRef = useRef<Promise<void>>(Promise.resolve());
  const uncertainCommandKeysRef = useRef<Partial<Record<
    'validate' | 'abandon',
    { identity: string; key: string }
  >>>({});
  formRef.current = form;
  draftRef.current = draft;
  etagRef.current = etag;
  const formDirtyRef = useRef(formDirty);
  const leaveConfirmationRef = useRef<Promise<boolean> | null>(null);
  formDirtyRef.current = formDirty;

  useNavigationBlocker(async (request) => {
    if (!formDirtyRef.current) return true;
    const target = new URL(request.target, window.location.origin);
    const current = new URL(
      `${request.fromPathname}${request.fromSearch}`,
      window.location.origin,
    );
    if (target.pathname === current.pathname && target.search === current.search) {
      return true;
    }

    if (!leaveConfirmationRef.current) {
      leaveConfirmationRef.current = confirmAction({
        title: 'Покинуть страницу без сохранения?',
        message: 'Несохранённые изменения в профиле будут потеряны.',
        confirmLabel: 'Покинуть страницу',
        cancelLabel: 'Остаться в редакторе',
        tone: 'warning',
      }).finally(() => {
        leaveConfirmationRef.current = null;
      });
    }
    return leaveConfirmationRef.current;
  });

  useEffect(() => {
    if (previousFormRef.current === form) return;
    previousFormRef.current = form;
    formRevisionRef.current += 1;
  }, [form]);

  useEffect(() => {
    if (!draftEnvelope || formDirty) return;
    // An autosave response can reach local state before the query observer.
    // Do not replace an acknowledged edit with the observer's older revision.
    const incoming = draftEnvelope.resource;
    if (shouldIgnoreOlderPushProfileDraftEnvelope(draftRef.current, incoming)) return;
    setDraft(incoming);
    setForm(normalizeForm(incoming.form));
    setEtag(draftEnvelope.etag);
    resetParticipationDefaults();
  }, [draftEnvelope, formDirty, normalizeForm, resetParticipationDefaults]);

  const applyDraftEnvelope = useCallback((
    envelope: PushProfileEnvelope<PushProfileDraft>,
    options: ApplyDraftEnvelopeOptions = {},
  ) => {
    const normalizedForm = normalizeForm(envelope.resource.form);
    draftRef.current = envelope.resource;
    etagRef.current = envelope.etag;
    setDraft(envelope.resource);
    setEtag(envelope.etag);
    if (!options.preserveLocalForm) {
      formRef.current = normalizedForm;
      setForm(normalizedForm);
      resetParticipationDefaults();
      formDirtyRef.current = false;
    } else {
      formDirtyRef.current = true;
    }
    queryClient.setQueryData(pushProfileKeys.draft(projectId, draftId), envelope);
  }, [draftId, normalizeForm, projectId, queryClient, resetParticipationDefaults]);

  const showMutationError = useCallback((caught: unknown) => {
    const isConflict = caught instanceof ApiError
      && (caught.status === 409 || caught.status === 412);
    setError(pushProfileErrorMessage(caught));
    setConflict(isConflict);
    if (isConflict) setSaveTransportState('CONFLICT');
  }, []);

  const idempotencyKeyForRetry = (operation: 'validate' | 'abandon', currentEtag: string) => {
    const identity = `${projectId}:${draftId}:${currentEtag}`;
    const existing = uncertainCommandKeysRef.current[operation];
    if (existing?.identity === identity) return existing.key;
    const key = createPushProfileIdempotencyKey(operation);
    uncertainCommandKeysRef.current[operation] = { identity, key };
    return key;
  };

  const clearIdempotencyKey = (operation: 'validate' | 'abandon', key: string) => {
    if (uncertainCommandKeysRef.current[operation]?.key === key) {
      delete uncertainCommandKeysRef.current[operation];
    }
  };

  const enqueueDraftSave = useCallback((
    snapshot: PushProfileFormV2,
    revision: number,
    automatic: boolean,
  ): Promise<PushProfileEnvelope<PushProfileDraft>> => {
    const operation = autosaveQueueRef.current.then(async () => {
      setSaveTransportState('SAVING');
      const currentDraft = draftRef.current;
      const currentEtag = etagRef.current;
      if (!currentDraft || !currentEtag) {
        throw new Error('Не удалось определить текущую версию черновика. Обновите страницу и повторите попытку.');
      }
      const envelope = await updatePushProfileDraft(
        projectId,
        currentDraft.id,
        currentEtag,
        snapshot as unknown as GeneratedPushProfileForm,
      );
      draftRef.current = envelope.resource;
      etagRef.current = envelope.etag;
      setDraft(envelope.resource);
      setEtag(envelope.etag);
      resetParticipationDefaults();
      queryClient.setQueryData(pushProfileKeys.draft(projectId, draftId), envelope);
      if (shouldAcknowledgePushProfileDraftSave({
        currentRevision: formRevisionRef.current,
        submittedRevision: revision,
        currentFormIsSubmittedSnapshot: formRef.current === snapshot,
      })) {
        // Acknowledge the server representation too: JSON field ordering and
        // optional defaults can differ from the submitted editor form.
        // Never replace an edit made while this request was in flight.
        const savedForm = normalizeForm(envelope.resource.form);
        formRef.current = savedForm;
        formDirtyRef.current = false;
        setForm(savedForm);
        setSaveTransportState('SAVED');
        if (automatic) {
          setError(null);
          setConflict(false);
        }
      }
      return envelope;
    });
    autosaveQueueRef.current = operation.then(
      () => undefined,
      caught => {
        const isConflict = caught instanceof ApiError
          && (caught.status === 409 || caught.status === 412);
        setSaveTransportState(draftSaveFailureState(isConflict));
        if (automatic) showMutationError(caught);
      },
    );
    return operation;
  }, [draftId, normalizeForm, projectId, queryClient, resetParticipationDefaults, showMutationError]);

  useEffect(() => {
    if (
      !formDirty
      || !form
      || !draft
      || !canEditProfile
      || draft.status !== 'DRAFT'
    ) return undefined;

    if (autosaveTimerRef.current !== null) {
      window.clearTimeout(autosaveTimerRef.current);
    }
    const snapshot = form;
    const revision = formRevisionRef.current;
    autosaveTimerRef.current = window.setTimeout(() => {
      autosaveTimerRef.current = null;
      void enqueueDraftSave(snapshot, revision, true).catch(() => undefined);
    }, PUSH_PROFILE_AUTOSAVE_DELAY_MS);

    return () => {
      if (autosaveTimerRef.current !== null) {
        window.clearTimeout(autosaveTimerRef.current);
        autosaveTimerRef.current = null;
      }
    };
  }, [canEditProfile, draft?.id, draft?.status, enqueueDraftSave, form, formDirty]);

  const update: FormUpdater = (updater) => {
    setForm((current) => {
      if (!current) return current;
      const next = normalizeForm(updater(current));
      formRef.current = next;
      formDirtyRef.current = !draftRef.current
        || JSON.stringify(next)
          !== JSON.stringify(normalizeForm(draftRef.current.form));
      return next;
    });
    setSaveTransportState('QUEUED');
    setNotice(null);
  };

  const persistAll = async (): Promise<string> => {
    if (!etagRef.current) {
      throw new Error('Не удалось определить текущую версию черновика. Обновите страницу и повторите попытку.');
    }
    if (autosaveTimerRef.current !== null) {
      window.clearTimeout(autosaveTimerRef.current);
      autosaveTimerRef.current = null;
    }
    await autosaveQueueRef.current;
    const currentForm = formRef.current;
    const currentDraft = draftRef.current;
    const currentEtag = etagRef.current;
    if (!currentForm || !currentDraft || !currentEtag) return currentEtag ?? '';
    const isDirty = JSON.stringify(normalizeForm(currentForm))
      !== JSON.stringify(normalizeForm(currentDraft.form));
    if (!isDirty) return currentEtag;
    const errors = errorsForForm(currentForm);
    if (errors.length > 0) throw new Error(errors[0]);
    const envelope = await enqueueDraftSave(
      currentForm,
      formRevisionRef.current,
      false,
    );
    return envelope.etag;
  };

  const run = async (name: string, operation: () => Promise<void>) => {
    setBusy(name);
    setError(null);
    setConflict(false);
    setNotice(null);
    try {
      await operation();
    } catch (caught) {
      showMutationError(caught);
    } finally {
      setBusy(null);
    }
  };

  const reloadLatest = async () => {
    setBusy('reload');
    setError(null);
    try {
      const latest = await getPushProfileDraft(projectId, draftId);
      applyDraftEnvelope(latest);
      setConflict(false);
      setSaveTransportState('SAVED');
      setNotice({
        intent: 'success',
        message: 'Загружена последняя версия черновика.',
      });
    } catch (caught) {
      showMutationError(caught);
    } finally {
      setBusy(null);
    }
  };

  const validate = () => run('validate', async () => {
    const currentEtag = await persistAll();
    const idempotencyKey = idempotencyKeyForRetry('validate', currentEtag);
    const envelope = await validatePushProfileDraft(
      projectId,
      draftId,
      currentEtag,
      idempotencyKey,
    );
    clearIdempotencyKey('validate', idempotencyKey);
    applyDraftEnvelope(envelope);
    setNotice(envelope.resource.validationState === 'VALID'
      ? { intent: 'success', message: 'Проверка пройдена. Профиль готов к публикации.' }
      : { intent: 'warning', message: 'Проверка завершена. Исправьте отмеченные настройки.' });
  });

  const publishReviewedRevision = async (
    directReview?: DraftChangeReview,
    reviewBaseUnavailable = false,
  ) => {
    const review = directReview ?? changeReview;
    if (!review || !canPublish) return;
    const confirmed = directReview ? true : await confirmAction({
      title: `Опубликовать редакцию ${review.revision}?`,
      message: review.baseProfileVersion === null
        ? 'Будет создана первая опубликованная версия профиля из показанной сохранённой редакции.'
        : `Будет опубликована показанная редакция на основе версии ${review.baseProfileVersion}.`,
      confirmLabel: 'Опубликовать версию',
      cancelLabel: 'Вернуться к сравнению',
      tone: 'warning',
    });
    if (!confirmed) return;

    await run('publish', async () => {
      if (!directReview && reviewBaseUnavailable) {
        throw new Error('Исходная версия для сравнения недоступна. Публикация остановлена.');
      }
      let publishEtag = review.publishEtag;
      if (!publishEtag) {
        const currentDraft = draftRef.current;
        const currentEtag = etagRef.current;
        if (!currentDraft
          || !currentEtag
          || formDirtyRef.current
          || currentDraft.id !== review.draftId
          || currentDraft.revision !== review.revision
          || currentEtag !== review.etag) {
          throw new Error('Черновик изменился после просмотра. Откройте сравнение заново перед публикацией.');
        }
        const validation = await validatePushProfileDraft(
          projectId,
          draftId,
          review.etag,
          review.validateIdempotencyKey,
        );
        const formChangedDuringValidation = JSON.stringify(
          normalizeForm(formRef.current ?? form ?? review.form),
        ) !== JSON.stringify(normalizeForm(review.form));
        if (formChangedDuringValidation) {
          applyDraftEnvelope(validation, { preserveLocalForm: true });
          setChangeReviewError(
            'Черновик изменился во время проверки. Публикация остановлена; откройте сравнение заново после сохранения.',
          );
          setNotice({
            intent: 'warning',
            message: 'Черновик изменился во время проверки. Опубликована не будет устаревшая редакция.',
          });
          return;
        }
        applyDraftEnvelope(validation);
        if (validation.resource.validationState !== 'VALID') {
          setChangeReviewError(
            'Профиль не опубликован: проверка нашла ошибки. Исправьте их и откройте сравнение заново.',
          );
          setNotice({
            intent: 'warning',
            message: 'Профиль не опубликован: проверка нашла ошибки. Исправьте отмеченные настройки.',
          });
          return;
        }
        publishEtag = validation.etag;
        const pending = pendingChangeReviewRef.current;
        if (pending?.publishIdempotencyKey === review.publishIdempotencyKey) {
          pendingChangeReviewRef.current = { ...pending, publishEtag };
        }
        setChangeReview(current => current?.etag === review.etag
          ? { ...current, publishEtag }
          : current);
      }
      const version = await publishPushProfileDraft(
        projectId,
        draftId,
        publishEtag,
        review.publishIdempotencyKey,
      );
      if (pendingChangeReviewRef.current?.publishIdempotencyKey
        === review.publishIdempotencyKey) {
        pendingChangeReviewRef.current = null;
      }
      setChangeReview(null);
      setChangeReviewError(null);
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: pushProfileKeys.families(projectId) }),
        queryClient.invalidateQueries({
          queryKey: pushProfileKeys.versions(projectId, familyId),
        }),
      ]);
      navigate(pushProfileFamilyHref(
        version.profileFamilyId,
        projectId,
        { version: version.version },
      ));
    });
  };

  const openChangeReview = (publishImmediately = false) => run(publishImmediately ? 'publish' : 'prepare-review', async () => {
    if (!canPublish) return;
    const currentEtag = await persistAll();
    const savedDraft = draftRef.current;
    if (!savedDraft || !currentEtag) {
      throw new Error('Не удалось получить сохранённую редакцию черновика для сравнения.');
    }
    const provenance = savedDraft as PushProfileDraft & DraftBaseProvenance;
    const baseProfileId = provenance.baseProfileId ?? null;
    const baseProfileVersion = provenance.baseProfileVersion ?? null;
    if ((baseProfileId === null) !== (baseProfileVersion === null)) {
      throw new Error('Происхождение черновика задано неполно. Обновите страницу и повторите попытку.');
    }
    const pendingReview = pendingChangeReviewRef.current;
    const canResumePendingReview = pendingReview?.draftId === savedDraft.id
      && ((pendingReview.revision === savedDraft.revision
        && pendingReview.etag === currentEtag)
        || pendingReview.publishEtag === currentEtag);
    const review: DraftChangeReview = canResumePendingReview
      ? pendingReview
      : {
        draftId: savedDraft.id,
        revision: savedDraft.revision,
        etag: currentEtag,
        form: savedDraft.form,
        configFingerprint: savedDraft.configFingerprint,
        baseProfileId,
        baseProfileVersion,
        validateIdempotencyKey: createPushProfileIdempotencyKey('validate-before-publish'),
        publishIdempotencyKey: createPushProfileIdempotencyKey('publish'),
      };
    // Keep command identity after the comparison closes. The ETag produced by
    // our own pre-publish validation is also the same saved review revision.
    pendingChangeReviewRef.current = review;
    setChangeReviewError(null);
    if (publishImmediately) {
      await publishReviewedRevision(review);
    } else {
      setChangeReview(review);
    }
  });

  const abandon = async () => {
    const confirmed = await confirmAction({
      title: 'Отказаться от черновика?',
      message: 'Черновик станет недоступен для редактирования. Опубликованные версии профиля не изменятся.',
      confirmLabel: 'Отказаться от черновика',
      cancelLabel: 'Остаться в редакторе',
      tone: 'warning',
    });
    if (!confirmed) return;

    await run('abandon', async () => {
      if (autosaveTimerRef.current !== null) {
        window.clearTimeout(autosaveTimerRef.current);
        autosaveTimerRef.current = null;
      }
      await autosaveQueueRef.current;
      const currentEtag = etagRef.current;
      if (!currentEtag) {
        throw new Error('Не удалось определить текущую версию черновика. Обновите страницу и повторите попытку.');
      }
      const idempotencyKey = idempotencyKeyForRetry('abandon', currentEtag);
      await abandonPushProfileDraft(
        projectId,
        draftId,
        currentEtag,
        idempotencyKey,
      );
      clearIdempotencyKey('abandon', idempotencyKey);
      await queryClient.invalidateQueries({ queryKey: pushProfileKeys.families(projectId) });
      formDirtyRef.current = false;
      navigate(pushProfileWithProject(PUSH_PROFILE_ROOT, projectId));
    });
  };

  const retrySave = () => run('retry-save', async () => {
    const currentForm = formRef.current;
    if (!currentForm) {
      throw new Error('Не удалось восстановить изменения для повторного сохранения. Обновите страницу и повторите попытку.');
    }
    await enqueueDraftSave(currentForm, formRevisionRef.current, false);
    setNotice({ intent: 'success', message: 'Черновик сохранён.' });
  });

  const dismissChangeReview = () => {
    setChangeReview(null);
    setChangeReviewError(null);
  };

  return {
    abandon,
    busy,
    changeReview,
    changeReviewError,
    conflict,
    dismissChangeReview,
    draft,
    error,
    etag,
    form,
    formDirty,
    notice,
    openChangeReview,
    publishReviewedRevision,
    reloadLatest,
    retrySave,
    saveTransportState,
    update,
    validate,
  };
};
