import React from 'react';
import { CircleCheck, CircleX } from 'lucide-react';
import {
  PushFeedbackBanner,
  PushFeedbackBody,
  PushField,
  PushInput,
  PushSelect,
  PushStatusBadge,
  PushTextarea,
} from './PushQualityPlatformUi';
import type { PushAuditProfileOption } from './api';
import { PushDraftRowsPreviewTable } from './PushDraftRowsPreviewTable';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  pushPreflightErrorLabel,
} from './pushQualityLabels';
import styles from './PushQualityPage.module.css';
import type {
  PushColumnMappingProposal,
  PushEvaluationResponse,
  PushPreflightError,
  PushReferenceSnapshotSummary,
} from './types';

type PushQualityRunMappingField = {
  field: keyof PushColumnMappingProposal;
  header: string;
  label: string;
  required: boolean;
};

const REQUIRED_INPUT_HEADERS: readonly PushQualityRunMappingField[] = [
  {
    field: 'pushTitle',
    header: 'push_title',
    label: PUSH_QUALITY_COLUMN_LABELS.pushTitle,
    required: true,
  },
  {
    field: 'pushText',
    header: 'push_text',
    label: PUSH_QUALITY_COLUMN_LABELS.pushText,
    required: true,
  },
];

const OPTIONAL_INPUT_HEADERS: readonly PushQualityRunMappingField[] = [
  {
    field: 'id',
    header: 'id',
    label: 'Идентификатор пользователя',
    required: false,
  },
  {
    field: 'insightTitle',
    header: 'insight_title',
    label: PUSH_QUALITY_COLUMN_LABELS.insightTitle,
    required: false,
  },
  {
    field: 'insightDescription',
    header: 'insight_description',
    label: PUSH_QUALITY_COLUMN_LABELS.insightDescription,
    required: false,
  },
];

const INPUT_MAPPING_FIELDS: readonly PushQualityRunMappingField[] = [
  ...REQUIRED_INPUT_HEADERS,
  ...OPTIONAL_INPUT_HEADERS,
];

type PushColumnMappingSelectorProps = Omit<PushQualityRunMappingField, 'label'> & {
  mapping: PushColumnMappingProposal;
  headers: string[];
  disabled?: boolean;
  onMappingChange: (
    field: keyof PushColumnMappingProposal,
    value: string,
  ) => void;
  className: string;
  label: React.ReactNode;
};

const PushColumnMappingSelector: React.FC<PushColumnMappingSelectorProps> = ({
  field,
  header,
  required,
  mapping,
  headers,
  disabled = false,
  onMappingChange,
  className,
  label,
}) => (
  <PushField
    className={className}
    label={label}
    required={required}
    hint={disabled ? 'Сначала выберите файл' : undefined}
  >
    <PushSelect
      aria-label={`Колонка для ${header}`}
      value={mapping[field] ?? ''}
      disabled={disabled}
      onChange={(_, data) => onMappingChange(field, data.value)}
    >
      <option value="">{required ? 'Выберите колонку' : 'Не использовать'}</option>
      {headers.map(candidate => (
        <option
          key={candidate}
          value={candidate}
          disabled={Object.entries(mapping).some(
            ([key, value]) => key !== field && value === candidate,
          )}
        >
          {candidate}
        </option>
      ))}
    </PushSelect>
  </PushField>
);

export type PushQualityRunMappingFieldsProps = {
  mapping: PushColumnMappingProposal;
  headers: string[];
  disabled?: boolean;
  onMappingChange: (
    field: keyof PushColumnMappingProposal,
    value: string,
  ) => void;
  insightMappingIncomplete: boolean;
  campaignContext: string;
  onCampaignContextChange: (context: string) => void;
};

export const PushQualityRunMappingFields: React.FC<
  PushQualityRunMappingFieldsProps
> = ({
  mapping,
  headers,
  disabled = false,
  onMappingChange,
  insightMappingIncomplete,
  campaignContext,
  onCampaignContextChange,
}) => (
  <div className={styles.runColumnMapping} data-run-column-mapping="true">
    {INPUT_MAPPING_FIELDS.map(field => (
      <PushColumnMappingSelector
        {...field}
        key={field.field}
        mapping={mapping}
        headers={headers}
        disabled={disabled}
        onMappingChange={onMappingChange}
        className={styles.runColumnMappingField}
        label={field.label}
      />
    ))}

    {insightMappingIncomplete && (
      <p className={styles.validationHint} role="alert">
        Для инсайта выберите одновременно `insight_title` и
        `insight_description` либо не используйте оба поля.
      </p>
    )}
    <label className={`${styles.field} ${styles.runColumnMappingField}`}>
      <span>Контекст кампании (необязательно)</span>
      <textarea
        value={campaignContext}
        onChange={event => onCampaignContextChange(event.target.value)}
        maxLength={4000}
        placeholder="Цель, ограничения и допустимый тон коммуникации"
      />
    </label>
  </div>
);

type PushQualityRunSetupProps = {
  draft: PushEvaluationResponse | null;
  provisional?: boolean;
  initialRunId?: string;
  selectedRunTab: string;
  overviewSectionId: string;
  fileSelectionControl?: React.ReactNode;
  fileSelectionFeedback?: React.ReactNode;
  fileSelectionAction?: React.ReactNode;
  selectedFileName?: string;
  auditName: string;
  auditDescription: string;
  auditMetadataSaveState: 'local' | 'saved' | 'saving' | 'unsaved' | 'error';
  auditMetadataError?: unknown;
  auditMetadataControlsDisabled?: boolean;
  onAuditNameChange: (value: string) => void;
  onAuditDescriptionChange: (value: string) => void;
  onRetryAuditMetadataSave: () => void;
  mapping: PushColumnMappingProposal;
  headers: string[];
  previewRows: Array<Record<string, string>>;
  automaticSchemaReady: boolean;
  schemaReady: boolean;
  insightMappingIncomplete: boolean;
  effectiveIgnoredHeaders: string[];
  unresolvedPreflightErrors: PushPreflightError[];
  profileId: string;
  profiles: PushAuditProfileOption[];
  profilesLoading: boolean;
  profilesSuccess: boolean;
  profilesError: boolean;
  selectedProfile: PushAuditProfileOption | null;
  referenceSnapshotId: string;
  referenceSnapshots: PushReferenceSnapshotSummary[];
  referenceSnapshotsLoading: boolean;
  campaignContext: string;
  draftPreviewFetching: boolean;
  draftPreviewError: boolean;
  startError: unknown;
  onMappingChange: (
    field: keyof PushColumnMappingProposal,
    value: string,
  ) => void;
  onProfileChange: (profileId: string) => void;
  onReferenceSnapshotChange: (snapshotId: string) => void;
  onCampaignContextChange: (context: string) => void;
  onRefreshPreview: () => void;
  errorText: (error: unknown) => string;
};

const AuditMetadataFields: React.FC<Pick<PushQualityRunSetupProps,
  | 'auditName'
  | 'auditDescription'
  | 'auditMetadataSaveState'
  | 'auditMetadataControlsDisabled'
  | 'onAuditNameChange'
  | 'onAuditDescriptionChange'
 >> = ({
  auditName,
  auditDescription,
  auditMetadataSaveState,
  auditMetadataControlsDisabled = false,
  onAuditNameChange,
  onAuditDescriptionChange,
}) => {
  const auditNameInvalid = !auditName.trim();
  const [auditNameTouched, setAuditNameTouched] = React.useState(false);
  const status = auditMetadataSaveState === 'saving'
    ? 'Сохраняем название и описание…'
    : auditMetadataSaveState === 'unsaved'
      ? 'Изменения сохранятся автоматически.'
      : auditMetadataSaveState === 'local'
        ? 'Название и описание сохранятся после загрузки файла.'
        : '';

  return (
    <div className={styles.auditMetadataFields}>
      <PushField
        className={styles.mappingField}
        label="Название аудита"
        required
        validationMessage={auditNameTouched && auditNameInvalid
          ? 'Укажите название аудита.'
          : undefined}
        validationState={auditNameTouched && auditNameInvalid ? 'error' : 'none'}
      >
        <PushInput
          aria-label="Название аудита"
          value={auditName}
          maxLength={160}
          required
          disabled={auditMetadataControlsDisabled}
          aria-invalid={auditNameTouched && auditNameInvalid}
          onBlur={() => setAuditNameTouched(true)}
          onChange={(_, data) => onAuditNameChange(data.value)}
        />
      </PushField>
      <PushField className={styles.mappingField} label="Описание">
        <PushTextarea
          aria-label="Описание аудита"
          value={auditDescription}
          maxLength={1000}
          rows={1}
          resize="none"
          autoResize
          disabled={auditMetadataControlsDisabled}
          onChange={(_, data) => onAuditDescriptionChange(data.value)}
        />
      </PushField>
      {status && (
        <p
          className={styles.auditMetadataSaveStatus}
          role="status"
          aria-live="polite"
        >
          {status}
        </p>
      )}
    </div>
  );
};

export const PushQualityRunSetup: React.FC<PushQualityRunSetupProps> = ({
  draft,
  provisional = false,
  initialRunId,
  selectedRunTab,
  overviewSectionId,
  fileSelectionControl,
  fileSelectionFeedback,
  fileSelectionAction,
  selectedFileName,
  auditName,
  auditDescription,
  auditMetadataSaveState,
  auditMetadataError,
  auditMetadataControlsDisabled,
  onAuditNameChange,
  onAuditDescriptionChange,
  onRetryAuditMetadataSave,
  mapping,
  headers,
  previewRows,
  automaticSchemaReady,
  schemaReady,
  insightMappingIncomplete,
  effectiveIgnoredHeaders,
  unresolvedPreflightErrors,
  profileId,
  profiles,
  profilesLoading,
  profilesSuccess,
  profilesError,
  selectedProfile,
  referenceSnapshotId,
  referenceSnapshots,
  referenceSnapshotsLoading,
  campaignContext,
  draftPreviewFetching,
  draftPreviewError,
  startError,
  onMappingChange,
  onProfileChange,
  onReferenceSnapshotChange,
  onCampaignContextChange,
  onRefreshPreview,
  errorText,
}) => {
  const setupFeedback = (
    <div className={styles.setupFeedback} data-run-setup-feedback="true">
      {draft && (
        <PushFeedbackBanner
          id={initialRunId ? overviewSectionId : undefined}
          intent="info"
        >
          <PushFeedbackBody>
            <strong>Файл загружен — оценка ещё не запущена.</strong>
            {' '}Проверьте предварительные результаты и нажмите
            «Запустить аудит».
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {fileSelectionFeedback}
      {auditMetadataSaveState === 'error' && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>
            <span>{errorText(auditMetadataError)}</span>
            <button
              type="button"
              className={styles.auditMetadataRetry}
              disabled={auditMetadataControlsDisabled || !auditName.trim()}
              onClick={onRetryAuditMetadataSave}
            >
              Повторить сохранение
            </button>
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {profilesSuccess && profiles.length === 0 && (
        <PushFeedbackBanner intent="warning">
          <PushFeedbackBody>
            Для проекта нет опубликованного профиля оценки.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {profilesError && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>Не удалось загрузить профили оценки.</PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {unresolvedPreflightErrors.length > 0 && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>
            {unresolvedPreflightErrors.map(error => pushPreflightErrorLabel(
              error.code,
              error.field,
              error.message,
            )).join(' · ')}
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {startError != null && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>{errorText(startError)}</PushFeedbackBody>
        </PushFeedbackBanner>
      )}
    </div>
  );

  if (!draft) {
    if (!provisional) return null;
    return (
      <div
        className={styles.pendingAuditLayout}
        data-pending-audit-layout="stacked"
        data-provisional-audit-setup="true"
      >
        <aside
          className={styles.pendingAuditSettings}
          data-pending-audit-settings="true"
          aria-label="Настройка аудита"
        >
          <section
            className={styles.card}
            aria-labelledby="setup-title"
          >
            <div className={styles.sectionHeading}>
              <div>
                <h2 id="setup-title">Настройте аудит</h2>
                <p>Настройте профиль, затем выберите файл для предпросмотра.</p>
              </div>
            </div>

            {setupFeedback}

            <AuditMetadataFields
              auditName={auditName}
              auditDescription={auditDescription}
              auditMetadataSaveState={auditMetadataSaveState}
              auditMetadataControlsDisabled={auditMetadataControlsDisabled}
              onAuditNameChange={onAuditNameChange}
              onAuditDescriptionChange={onAuditDescriptionChange}
            />

            <div className={styles.setupRules}>
              <div className={styles.setupRulesGrid}>
                <PushField
                  className={styles.mappingField}
                  label="Профиль оценки"
                  hint={!initialRunId && selectedProfile
                    ? selectedProfile.aiMode === 'DECISION'
                      ? 'AI-проверки этой версии могут влиять на итог.'
                      : selectedProfile.aiMode === 'LEGACY'
                        ? 'Системный неизменяемый профиль предыдущей версии.'
                        : 'AI-проверки используются как подсказки и не могут самостоятельно ужесточить итог.'
                    : undefined}
                  required
                >
                  <PushSelect
                    aria-label="Профиль оценки"
                    value={profileId}
                    onChange={(_, data) => onProfileChange(data.value)}
                    disabled={profilesLoading}
                  >
                    <option value="">
                      {profilesLoading ? 'Загрузка профилей…' : 'Выберите профиль'}
                    </option>
                    {profiles.map(profile => (
                      <option key={profile.id} value={profile.id}>
                        {profile.name} · v{profile.version}
                        {profile.defaultProfile ? ' · По умолчанию' : ''}
                      </option>
                    ))}
                  </PushSelect>
                </PushField>
                <PushField
                  className={`${styles.mappingField} ${styles.setupFileField}`}
                  label="Файл для аудита"
                  hint={selectedFileName?.trim()
                    ? 'Файл выбран для загрузки в этот аудит.'
                    : 'Выберите CSV или XLSX; предпросмотр появится после загрузки.'}
                >
                  <div className={styles.setupFileControl}>
                    {fileSelectionControl}
                    <span
                      className={styles.setupFileName}
                      title={selectedFileName?.trim() || undefined}
                    >
                      {selectedFileName?.trim() || 'Файл не выбран'}
                    </span>
                  </div>
                  {fileSelectionAction && (
                    <div className={styles.setupFileFeedback}>
                      {fileSelectionAction}
                    </div>
                  )}
                </PushField>
              </div>
            </div>

          </section>
        </aside>

        <div className={styles.pendingAuditMain} data-pending-audit-main="true">
          <PushDraftRowsPreviewTable
            provisional
            sectionId={overviewSectionId}
            headers={[]}
            mapping={mapping}
            rows={[]}
            isFetching={false}
            isError={false}
            onRefresh={() => undefined}
          />
        </div>
      </div>
    );
  }

  if (draft.evaluationStarted
    || (initialRunId && selectedRunTab !== 'overview')) return null;

  return (
    <div
      className={styles.pendingAuditLayout}
      data-pending-audit-layout="stacked"
    >
      <aside
        className={styles.pendingAuditSettings}
        data-pending-audit-settings="true"
        aria-label="Настройка аудита"
      >
        <section
          className={styles.card}
          aria-labelledby="setup-title"
        >
          <div className={styles.sectionHeading}>
            <div>
              <h2 id="setup-title">Настройте аудит</h2>
              <p>Изменения формы сами по себе не запускают оценку.</p>
            </div>
          </div>

          {setupFeedback}

          <AuditMetadataFields
            auditName={auditName}
            auditDescription={auditDescription}
            auditMetadataSaveState={auditMetadataSaveState}
            auditMetadataControlsDisabled={auditMetadataControlsDisabled}
            onAuditNameChange={onAuditNameChange}
            onAuditDescriptionChange={onAuditDescriptionChange}
          />

          {!initialRunId && (
            <div
              className={styles.schemaChecklist}
              data-ready={schemaReady}
            >
              <div className={styles.schemaChecklistHeader} role="status" aria-live="polite">
                <div>
                  <strong>
                    {automaticSchemaReady
                      ? 'Колонки Input v2 распознаны автоматически'
                      : schemaReady
                        ? 'Ручное сопоставление заполнено'
                        : 'Сопоставьте обязательные поля'}
                  </strong>
                  <span>
                    Для запуска достаточно заголовка и текста push. ID и
                    инсайт добавляют контекст для дополнительных проверок.
                  </span>
                </div>
                <PushStatusBadge
                  tone={schemaReady ? 'success' : 'danger'}
                  icon={schemaReady ? <CircleCheck /> : <CircleX />}
                >
                  Input v2 · Push обязателен
                </PushStatusBadge>
              </div>

              <div className={styles.mappingGroups}>
                <div className={styles.mappingGroup}>
                  <h3>Колонки push</h3>
                  <div className={`${styles.mappingGrid} ${styles.mappingGridRequired}`}>
                    {REQUIRED_INPUT_HEADERS.map(field => (
                      <PushColumnMappingSelector
                        {...field}
                        key={field.field}
                        mapping={mapping}
                        headers={headers}
                        onMappingChange={onMappingChange}
                        className={styles.mappingField}
                        label={<>{field.label} <code>{field.header}</code></>}
                      />
                    ))}
                  </div>
                </div>
                <div className={styles.mappingGroup}>
                  <div>
                    <h3>Дополнительный контекст</h3>
                    <p>ID можно не передавать. Для инсайта выберите обе его колонки.</p>
                  </div>
                  <div className={`${styles.mappingGrid} ${styles.mappingGridOptional}`}>
                    {OPTIONAL_INPUT_HEADERS.map(field => (
                      <PushColumnMappingSelector
                        {...field}
                        key={field.field}
                        mapping={mapping}
                        headers={headers}
                        onMappingChange={onMappingChange}
                        className={styles.mappingField}
                        label={<>{field.label} <code>{field.header}</code></>}
                      />
                    ))}
                  </div>
                </div>
              </div>

              {insightMappingIncomplete && (
                <p className={styles.validationHint} role="alert">
                  Для инсайта выберите одновременно `insight_title` и
                  `insight_description` либо не используйте оба поля.
                </p>
              )}
              {effectiveIgnoredHeaders.length > 0 && (
                <p className={styles.ignoredHeaders}>
                  <strong>Не участвуют в проверке:</strong>{' '}
                  {effectiveIgnoredHeaders.map(header => <code key={header}>{header}</code>)}
                </p>
              )}
              {!schemaReady && (
                <p className={styles.validationHint}>
                  {`Сопоставьте разные колонки для «${PUSH_QUALITY_COLUMN_LABELS.pushTitle}» и «${PUSH_QUALITY_COLUMN_LABELS.pushText}». ID и инсайт можно не использовать.`}
                </p>
              )}
            </div>
          )}

          <div className={styles.setupRules}>
            {!initialRunId && <h3>Правила проверки</h3>}
            <div className={styles.setupRulesGrid}>
              <PushField
                className={styles.mappingField}
                label="Профиль оценки"
                hint={!initialRunId && selectedProfile
                  ? selectedProfile.aiMode === 'DECISION'
                    ? 'AI-проверки этой версии могут влиять на итог.'
                    : selectedProfile.aiMode === 'LEGACY'
                      ? 'Системный неизменяемый профиль предыдущей версии.'
                      : 'AI-проверки используются как подсказки и не могут самостоятельно ужесточить итог.'
                  : undefined}
                required
              >
                <PushSelect
                  aria-label="Профиль оценки"
                  value={profileId}
                  onChange={(_, data) => onProfileChange(data.value)}
                  disabled={profilesLoading}
                >
                  <option value="">
                    {profilesLoading ? 'Загрузка профилей…' : 'Выберите профиль'}
                  </option>
                  {profiles.map(profile => (
                    <option key={profile.id} value={profile.id}>
                      {profile.name} · v{profile.version}
                      {profile.defaultProfile ? ' · По умолчанию' : ''}
                    </option>
                  ))}
                </PushSelect>
              </PushField>

              {fileSelectionControl && (
                <PushField
                  className={`${styles.mappingField} ${styles.setupFileField}`}
                  label="Файл для аудита"
                >
                  <div className={styles.setupFileControl}>
                    {fileSelectionControl}
                    <span
                      className={styles.setupFileName}
                      title={selectedFileName?.trim()
                        || draft.sourceFilename?.trim()
                        || undefined}
                    >
                      {selectedFileName?.trim()
                        || draft.sourceFilename?.trim()
                        || 'Файл не выбран'}
                    </span>
                  </div>
                  {fileSelectionAction && (
                    <div className={styles.setupFileFeedback}>
                      {fileSelectionAction}
                    </div>
                  )}
                </PushField>
              )}

              {!initialRunId && (
                <PushField className={styles.mappingField} label="Источник истины">
                  <PushSelect
                    aria-label="Источник истины"
                    value={referenceSnapshotId}
                    onChange={(_, data) => onReferenceSnapshotChange(data.value)}
                    disabled={referenceSnapshotsLoading}
                  >
                    <option value="">
                      {referenceSnapshotsLoading
                        ? 'Загрузка снимков…'
                        : 'Без проверки по источникам истины'}
                    </option>
                    {referenceSnapshots.map(snapshot => (
                      <option key={snapshot.id} value={snapshot.id}>
                        {snapshot.name} · v{snapshot.version}
                      </option>
                    ))}
                  </PushSelect>
                </PushField>
              )}

              {!initialRunId && (
                <label className={`${styles.field} ${styles.setupCampaignField}`}>
                  <span>Контекст кампании (необязательно)</span>
                  <textarea
                    value={campaignContext}
                    onChange={event => onCampaignContextChange(event.target.value)}
                    maxLength={4000}
                    placeholder="Цель, ограничения и допустимый тон коммуникации"
                  />
                </label>
              )}
            </div>
          </div>

        </section>
      </aside>

      <div className={styles.pendingAuditMain} data-pending-audit-main="true">
        {!initialRunId && <section className={styles.summaryGrid}>
          <article className={styles.metricCard}>
            <span>Строк</span>
            <strong>{draft.preflight.totalRows.toLocaleString('ru-RU')}</strong>
          </article>
          <article className={styles.metricCard}>
            <span>Кодировка</span>
            <strong>{draft.preflight.encoding}</strong>
          </article>
          <article className={styles.metricCard}>
            <span>Разделитель</span>
            <strong>{draft.preflight.delimiter === ',' ? 'Запятая' : draft.preflight.delimiter}</strong>
          </article>
          <article className={styles.metricCard}>
            <span>SHA-256</span>
            <code title={draft.sourceSha256}>{draft.sourceSha256.slice(0, 12)}…</code>
          </article>
        </section>}

        <PushDraftRowsPreviewTable
          runId={draft.runId}
          headers={headers}
          mapping={mapping}
          rows={previewRows}
          isFetching={draftPreviewFetching}
          isError={draftPreviewError}
          onRefresh={onRefreshPreview}
        />
      </div>
    </div>
  );
};
