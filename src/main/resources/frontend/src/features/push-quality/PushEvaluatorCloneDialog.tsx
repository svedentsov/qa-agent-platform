import React, { useRef, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { useUserStore } from '../../state/useUserStore';
import { can } from '../iam/permissions/permissionSelectors';
import { Modal } from '../../components/Modal';
import { PushButton, PushFeedbackBanner, PushField, PushInput, PushTextarea } from './PushQualityPlatformUi';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { cloneGlobalPushEvaluatorVersion, createGlobalPushEvaluatorIdempotencyKey, getPushEvaluatorCloneSource,
  type ClonePushEvaluatorRequest } from './pushGlobalEvaluatorApi';
import { pushErrorText } from './pushQualityLabels';
import styles from './PushEvaluatorCloneDialog.module.css';

const versionHref = (projectId: string, code: string, versionId: string) => (
  `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(code)}?`
  + new URLSearchParams({ projectId, evaluatorVersionId: versionId, tab: 'definition' })
);

/** A durable source link is still available after a reload or later version edits. */
export const PushEvaluatorCloneProvenance: React.FC<{ projectId: string; evaluatorCode: string }> = props => {
  const user = useUserStore(state => state.user);
  const canRead = can(user, 'PUSH_QUALITY_PROFILE_READ');
  const query = useQuery({
    queryKey: ['push-evaluator-clone-source', user?.id, user?.authorizationStamp, canRead, props.projectId, props.evaluatorCode],
    queryFn: () => getPushEvaluatorCloneSource(props.projectId, props.evaluatorCode),
    enabled: canRead, retry: false, staleTime: 60_000, gcTime: 0, placeholderData: undefined,
  });
  if (!canRead) return null;
  if (query.isError) return <p className={styles.provenance}>Источник создания не загружен.{' '}
    <PushButton appearance="transparent" onClick={() => void query.refetch()}>Повторить</PushButton></p>;
  const source = query.data?.source;
  if (!source) return null;
  return <p className={styles.provenance} data-push-evaluator-clone-source>Создана на основе{' '}
    <PushQualityNavigationLink href={versionHref(props.projectId, source.sourceEvaluatorCode, source.sourceVersionId)}>
      {source.sourceEvaluatorCode} · v{source.sourceVersion}
    </PushQualityNavigationLink>
  </p>;
};

export const PushEvaluatorCloneDialog: React.FC<{
  projectId: string; evaluatorCode: string; versionId: string; version: number;
  label: string; description: string; dirty: boolean; onClose: () => void;
}> = props => {
  const [code, setCode] = useState(`${props.evaluatorCode.slice(0, 105)}_COPY`);
  const [label, setLabel] = useState(`${props.label.slice(0, 190)} — копия`);
  const [description, setDescription] = useState(props.description);
  const attempt = useRef<{ fingerprint: string; key: string } | null>(null);
  const mutation = useMutation({
    mutationFn: (body: ClonePushEvaluatorRequest) => {
      const fingerprint = JSON.stringify(body);
      if (attempt.current?.fingerprint !== fingerprint) attempt.current = {
        fingerprint, key: createGlobalPushEvaluatorIdempotencyKey('clone'),
      };
      return cloneGlobalPushEvaluatorVersion(props.evaluatorCode, props.versionId, body, attempt.current.key);
    },
  });
  const valid = /^[A-Z][A-Z0-9_]{1,119}$/.test(code) && code !== props.evaluatorCode
    && label.trim().length > 0 && description.trim().length > 0;
  return <Modal isOpen onClose={props.onClose} beforeClose={() => !mutation.isPending}
    title="Создать на основе выбранной версии" maxWidth="560px"
    footer={<>
      <PushButton appearance="subtle" disabled={mutation.isPending} onClick={props.onClose}>Закрыть</PushButton>
      {!mutation.isSuccess && <PushButton appearance="primary" type="submit" form="push-evaluator-clone-form"
        disabled={!valid || mutation.isPending}>{mutation.isPending ? 'Создаём…' : 'Создать черновик'}</PushButton>}
    </>}>
    {mutation.data ? <div className={styles.form}>
      <PushFeedbackBanner intent="success" title="Новая проверка создана">
        Черновик v1 готов к редактированию и пробному запуску.
      </PushFeedbackBanner>
      <PushQualityNavigationLink className={styles.openLink}
        href={versionHref(props.projectId, mutation.data.evaluatorCode, mutation.data.versionId)}>
        Открыть новую проверку
      </PushQualityNavigationLink>
    </div> : <form id="push-evaluator-clone-form" className={styles.form} onSubmit={event => {
      event.preventDefault();
      if (valid && !mutation.isPending) mutation.mutate({ evaluatorCode: code, label: label.trim(), description: description.trim() });
    }}>
      <p className={styles.copy}>Источник: <strong>{props.label} · v{props.version}</strong>.
        Содержание, модель и настройки сохранятся в новой проверке. Её выпуск и подключение к профилям выполняются отдельно.</p>
      {props.dirty && <PushFeedbackBanner intent="info">Копируется сохранённая версия v{props.version}.
        Изменения в открытом редакторе останутся в исходной проверке.</PushFeedbackBanner>}
      <PushField label="Код новой проверки" required>
        <PushInput aria-label="Код новой проверки" value={code} maxLength={120} required disabled={mutation.isPending}
          pattern="[A-Z][A-Z0-9_]{1,119}" onChange={(_, data) => setCode(data.value.toUpperCase())} />
        <span className={styles.hint}>Латинские буквы, цифры и подчёркивание. Код должен быть уникальным.</span>
      </PushField>
      <PushField label="Название новой проверки" required>
        <PushInput aria-label="Название новой проверки" value={label} maxLength={200} required disabled={mutation.isPending}
          onChange={(_, data) => setLabel(data.value)} />
      </PushField>
      <PushField label="Описание новой проверки" required>
        <PushTextarea aria-label="Описание новой проверки" value={description} maxLength={2000} required
          disabled={mutation.isPending} onChange={(_, data) => setDescription(data.value)} />
      </PushField>
      {mutation.isError && <PushFeedbackBanner intent="error" title="Черновик не создан">
        {pushErrorText(mutation.error, 'Проверьте уникальность кода и повторите создание.')}
      </PushFeedbackBanner>}
    </form>}
  </Modal>;
};
