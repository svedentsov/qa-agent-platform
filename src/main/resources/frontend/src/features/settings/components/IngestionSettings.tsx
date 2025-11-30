import React from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingsInput } from './SettingsInput';
import styles from '../SettingsPage.module.css';

export const IngestionSettings = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    if (isLoading || !settings) return <div className={styles.loading}>Загрузка настроек...</div>;

    return (
        <div className={styles.panel}>
            <h2 className={styles.panelTitle}>Индексация и Reranking</h2>
            <p className={styles.panelDescription}>
                Параметры разбиения текста на чанки (Chunking) и тонкая настройка стратегий переранжирования.
                Влияют на то, как система "понимает" и приоритизирует документы.
            </p>

            <div className={styles.sectionHeader}>Чанкинг (Разбиение текста)</div>
             <div className={styles.panelContent}>
                <SettingsInput
                    label="Размер чанка (Tokens)"
                    description="Оптимально: 512-1024. Меньше = точнее поиск, больше = больше контекста."
                    settingKey="app.ingestion.chunking.default-chunk-size"
                    value={settings['app.ingestion.chunking.default-chunk-size'] || '512'}
                    type="number"
                    onUpdate={updateSetting}
                />
                <SettingsInput
                    label="Перекрытие (Overlap)"
                    description="Количество токенов для сохранения контекста на границах."
                    settingKey="app.ingestion.chunking.chunk-overlap"
                    value={settings['app.ingestion.chunking.chunk-overlap'] || '64'}
                    type="number"
                    onUpdate={updateSetting}
                />
            </div>

            <br />

            <div className={styles.sectionHeader}>Стратегии Reranking</div>
            <div className={styles.panelContent}>
                {/* ... инпуты ... */}
                 <div className={styles.settingRow}>
                    <div className={styles.settingInfo}>
                        <label className={styles.settingLabel}>Keyword Boost Factor</label>
                        <p className={styles.settingDesc}>Усиливает документы с точным совпадением ключевых слов.</p>
                        <code className={styles.settingKey}>app.reranking.strategies.keyword-boost.boost-factor</code>
                    </div>
                    <div className={styles.settingControl}>
                         <input
                            type="number"
                            step="0.1"
                            className={styles.input}
                            value={settings['app.reranking.strategies.keyword-boost.boost-factor'] || '0.1'}
                            onChange={(e) => updateSetting('app.reranking.strategies.keyword-boost.boost-factor', e.target.value)}
                        />
                    </div>
                </div>

                <div className={styles.settingRow}>
                    <div className={styles.settingInfo}>
                        <label className={styles.settingLabel}>Diversity Lambda (MMR)</label>
                        <p className={styles.settingDesc}>0.0 = Максимальное разнообразие, 1.0 = Максимальная релевантность.</p>
                        <code className={styles.settingKey}>app.reranking.strategies.diversity.lambda</code>
                    </div>
                    <div className={styles.settingControl}>
                         <input
                            type="number"
                            step="0.1"
                            min="0"
                            max="1"
                            className={styles.input}
                            value={settings['app.reranking.strategies.diversity.lambda'] || '0.5'}
                            onChange={(e) => updateSetting('app.reranking.strategies.diversity.lambda', e.target.value)}
                        />
                    </div>
                </div>
            </div>

             <br />

            <div className={styles.sectionHeader}>Стратегия сборки контекста</div>
            <div className={styles.panelContent}>
                 <div className={styles.settingRow}>
                    <div className={styles.settingInfo}>
                        <label className={styles.settingLabel}>Arrangement Strategy</label>
                        <p className={styles.settingDesc}>Как располагать документы в промпте.</p>
                        <code className={styles.settingKey}>app.rag.arrangement-strategy</code>
                    </div>
                    <div className={styles.settingControl}>
                        <select
                            className={styles.select}
                            value={settings['app.rag.arrangement-strategy'] || 'sandwich'}
                            onChange={(e) => updateSetting('app.rag.arrangement-strategy', e.target.value)}
                        >
                            <option value="sandwich">Sandwich (Best at ends)</option>
                            <option value="recency">Recency (Newest first)</option>
                            <option value="passthrough">Passthrough (As is)</option>
                        </select>
                    </div>
                </div>
            </div>
        </div>
    );
};
