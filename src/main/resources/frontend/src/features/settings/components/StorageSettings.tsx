import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingsInput } from './SettingsInput';
import styles from '../SettingsPage.module.css';

export const StorageSettings = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    if (isLoading || !settings) return <div className={styles.loading}>Загрузка настроек...</div>;

    return (
        <div className={styles.panel}>
            <h2 className={styles.panelTitle}>RAG и Векторный Поиск</h2>
            <p className={styles.panelDescription}>
                Параметры, управляющие точностью и полнотой поиска (Retrieval).
                Изменение этих значений напрямую влияет на качество ответов RAG-системы.
            </p>
            <div className={styles.panelContent}>
               <SettingsInput
                    label="Top K"
                    description="Количество документов, извлекаемых из векторной базы за один поиск."
                    settingKey="app.rag.retrieval.hybrid.vector-search.top-k"
                    value={settings['app.rag.retrieval.hybrid.vector-search.top-k'] || '5'}
                    type="number"
                    onUpdate={updateSetting}
                />
                <SettingsInput
                    label="Similarity Threshold"
                    description="Минимальный порог схожести (0.0 - 1.0). Документы ниже этого порога отбрасываются."
                    settingKey="app.rag.retrieval.hybrid.vector-search.similarity-threshold"
                    value={settings['app.rag.retrieval.hybrid.vector-search.similarity-threshold'] || '0.7'}
                    type="number"
                    onUpdate={updateSetting}
                />
                <SettingsInput
                    label="Reranking"
                    description="Включить второй этап переранжирования (Reranker) для повышения точности."
                    settingKey="app.reranking.enabled"
                    value={settings['app.reranking.enabled'] || 'true'}
                    type="boolean"
                    onUpdate={updateSetting}
                />
            </div>
        </div>
    );
};
