import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingsInput } from './SettingsInput';
import styles from '../SettingsPage.module.css';

export const LlmConnectionSettings = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    if (isLoading || !settings) return <div className={styles.loading}>Загрузка настроек...</div>;

    return (
        <div className={styles.panel}>
            <h2 className={styles.panelTitle}>Подключение к Ollama</h2>
            <p className={styles.panelDescription}>
                Настройте соединение с локальным сервером Ollama для выполнения генеративных задач и создания эмбеддингов.
                Убедитесь, что сервер запущен и доступен по указанному URL.
            </p>

            <div className={styles.panelContent}>
                <SettingsInput
                    label="Ollama Base URL"
                    description="Адрес сервера Ollama API (например, http://localhost:11434)."
                    settingKey="spring.ai.ollama.base-url"
                    value={settings['spring.ai.ollama.base-url'] || 'http://localhost:11434'}
                    onUpdate={updateSetting}
                />
                {/* ... остальные инпуты ... */}
                 <SettingsInput
                    label="Chat Model"
                    description="Имя модели для чата и генерации (например, llama3, mistral)."
                    settingKey="spring.ai.ollama.chat.options.model"
                    value={settings['spring.ai.ollama.chat.options.model'] || 'llama3'}
                    onUpdate={updateSetting}
                />
                <SettingsInput
                    label="Embedding Model"
                    description="Имя модели для создания векторов (например, mxbai-embed-large)."
                    settingKey="spring.ai.ollama.embedding.options.model"
                    value={settings['spring.ai.ollama.embedding.options.model'] || 'mxbai-embed-large'}
                    onUpdate={updateSetting}
                />
                 <SettingsInput
                    label="Temperature"
                    description="Креативность модели (0.0 - строгая, 1.0 - креативная)."
                    settingKey="spring.ai.ollama.chat.options.temperature"
                    value={settings['spring.ai.ollama.chat.options.temperature'] || '0.7'}
                    type="number"
                    onUpdate={updateSetting}
                />
            </div>
        </div>
    );
};
