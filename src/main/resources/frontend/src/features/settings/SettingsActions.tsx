import React from 'react';
import { Save, RotateCcw, Loader2 } from 'lucide-react';
import { useSettingsContext } from './SettingsContext';
import styles from './SettingsActions.module.css';

export const SettingsActions = () => {
    const { isDirty, isSaving, saveChanges, cancelChanges } = useSettingsContext();

    return (
        <div
            className={`${styles.actionBar} ${isDirty ? styles.visible : ''}`}
            data-settings-actions
            data-visible={isDirty ? 'true' : 'false'}
        >
            <span className={styles.unsavedText}>
                {isDirty ? 'Есть несохраненные изменения' : ''}
            </span>

            <button
                className={`${styles.button} ${styles.cancelButton}`}
                onClick={cancelChanges}
                disabled={!isDirty || isSaving}
                type="button"
            >
                <RotateCcw size={16} style={{ marginRight: '0.5rem' }} />
                Отменить
            </button>

            <button
                className={`${styles.button} ${styles.saveButton}`}
                onClick={saveChanges}
                disabled={!isDirty || isSaving}
                type="button"
            >
                {isSaving ? (
                    <Loader2 size={16} className="animate-spin" style={{ marginRight: '0.5rem' }} />
                ) : (
                    <Save size={16} style={{ marginRight: '0.5rem' }} />
                )}
                Сохранить
            </button>
        </div>
    );
};
