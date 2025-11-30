import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingsInput } from './SettingsInput';
import styles from '../SettingsPage.module.css';

export const LlmSettings = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    if (isLoading || !settings) return <div className={styles.loading}>Загрузка настроек...</div>;

    return (
        <div className={styles.panel}>
            <h2 className={styles.panelTitle}>Параметры LLM (Ollama)</h2>
            <div className={styles.panelContent}>
                <SettingsInput
                    label="Fallback Model"
                    description="Модель, используемая если основная недоступна."
                    settingKey="app.llm.fallback-model"
                    value={settings['app.llm.fallback-model'] || 'phi3'}
                    onUpdate={updateSetting}
                />
                <SettingsInput
                    label="Max Context Tokens"
                    description="Лимит токенов контекстного окна. Влияет на объем документов в RAG."
                    settingKey="app.context.max-tokens"
                    value={settings['app.context.max-tokens'] || '8000'}
                    type="number"
                    onUpdate={updateSetting}
                />
            </div>
        </div>
    );
};
