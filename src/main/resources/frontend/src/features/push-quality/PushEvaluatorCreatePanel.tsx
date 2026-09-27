import {
  PushButton,
  PushField,
  PushInput,
  PushTextarea,
} from './PushQualityPlatformUi';
import type { FC } from 'react';
import type { PushEvaluatorCreateDraft } from './pushEvaluatorCatalogModel';
import styles from './PushEvaluatorLibraryWorkspace.module.css';

export const PushEvaluatorCreatePanel: FC<{
  open: boolean;
  draft: PushEvaluatorCreateDraft;
  error: string;
  busy: boolean;
  onDraftChange: (field: keyof PushEvaluatorCreateDraft, value: string) => void;
  onCancel: () => void;
  onCreate: () => void;
}> = ({ open, draft, error, busy, onDraftChange, onCancel, onCreate }) => {
  if (!open) return null;

  return (
    <section className={styles.globalCreatePanel}>
      <h2>Новая глобальная проверка</h2>
      <p>
        Definition и все её версии создаются один раз для всей системы.
        В проектах настраиваются только привязки профиля и справочники.
      </p>
      <div className={styles.globalCreateGrid}>
        <PushField label="Код">
          <PushInput
            value={draft.evaluatorCode}
            onChange={(_, data) => onDraftChange('evaluatorCode', data.value)}
          />
        </PushField>
        <PushField label="Группа каталога">
          <PushInput
            value={draft.familyCode}
            onChange={(_, data) => onDraftChange('familyCode', data.value)}
          />
        </PushField>
        <PushField label="Название">
          <PushInput
            value={draft.label}
            onChange={(_, data) => onDraftChange('label', data.value)}
          />
        </PushField>
        <PushField label="Описание">
          <PushTextarea
            value={draft.description}
            onChange={(_, data) => onDraftChange('description', data.value)}
          />
        </PushField>
      </div>
      {error && <p className={styles.globalError}>{error}</p>}
      <div className={styles.globalCreateActions}>
        <PushButton onClick={onCancel}>Отмена</PushButton>
        <PushButton
          appearance="primary"
          disabled={busy || !draft.label.trim() || !draft.description.trim()}
          onClick={onCreate}
        >
          {busy ? 'Создаём…' : 'Создать'}
        </PushButton>
      </div>
    </section>
  );
};
