import React, { useState, useEffect } from 'react';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingRow } from '../composites/SettingRow';
import { SettingInput } from '../primitives/Inputs';

/**
 * Организм: Панель настройки подключения к LLM.
 * Использует хуки для логики и композиты для отображения.
 */
export const LlmConnectionPanel = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    // Внутренний компонент для управления состоянием инпута (debounce/blur)
    // Вынесен сюда для изоляции логики поведения конкретного поля
    const BufferedInput = ({ value, onCommit, type = 'text' }: { value: string, onCommit: (val: string) => void, type?: string }) => {
        const [localValue, setLocalValue] = useState(value);
        useEffect(() => setLocalValue(value), [value]);

        return (
            <SettingInput
                type={type}
                value={localValue}
                onChange={(e) => setLocalValue(e.target.value)}
                onBlur={() => { if (localValue !== value) onCommit(localValue); }}
                onKeyDown={(e) => { if (e.key === 'Enter') e.currentTarget.blur(); }}
            />
        );
    };

    if (isLoading || !settings) return <p>Загрузка...</p>;

    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
            <SettingRow
                label="Ollama Base URL"
                description="Адрес сервера Ollama API. Должен быть доступен с бэкенда."
                settingKey="spring.ai.ollama.base-url"
            >
                <BufferedInput
                    value={settings['spring.ai.ollama.base-url'] || 'http://localhost:11434'}
                    onCommit={(val) => updateSetting('spring.ai.ollama.base-url', val)}
                />
            </SettingRow>

            <SettingRow
                label="Chat Model"
                description="Имя модели для генерации ответов (например, llama3, mistral)."
                settingKey="spring.ai.ollama.chat.options.model"
            >
                <BufferedInput
                    value={settings['spring.ai.ollama.chat.options.model'] || 'llama3'}
                    onCommit={(val) => updateSetting('spring.ai.ollama.chat.options.model', val)}
                />
            </SettingRow>

            <SettingRow
                label="Embedding Model"
                description="Модель для векторизации текста (например, mxbai-embed-large)."
                settingKey="spring.ai.ollama.embedding.options.model"
            >
                <BufferedInput
                    value={settings['spring.ai.ollama.embedding.options.model'] || 'mxbai-embed-large'}
                    onCommit={(val) => updateSetting('spring.ai.ollama.embedding.options.model', val)}
                />
            </SettingRow>

            <SettingRow
                label="Temperature"
                description="Степень креативности (0.0 - детерминированный, 1.0 - случайный)."
                settingKey="spring.ai.ollama.chat.options.temperature"
            >
                <BufferedInput
                    type="number"
                    value={settings['spring.ai.ollama.chat.options.temperature'] || '0.7'}
                    onCommit={(val) => updateSetting('spring.ai.ollama.chat.options.temperature', val)}
                />
            </SettingRow>
        </div>
    );
};
