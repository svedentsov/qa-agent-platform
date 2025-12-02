import React, { useState, useEffect } from 'react';
import { useMutation } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Loader2, Link, CheckCircle, AlertCircle } from 'lucide-react';
import { api } from '@/api';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingRow } from '../composites/SettingRow';
import { SettingInput } from '../primitives/Inputs';

/**
 * Организм: Панель настройки подключения к LLM.
 */
export const LlmConnectionPanel = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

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

    // Мутация для быстрой проверки доступности LLM через новый легковесный эндпоинт
    const testLlmMutation = useMutation({
        // ИСПРАВЛЕНО: Используем api.checkLlmHealth вместо заглушки с testAgent
        mutationFn: api.checkLlmHealth,
        onSuccess: () => {
             toast.success('Связь с LLM установлена успешно!', { icon: <CheckCircle color="hsl(142.1 76.2% 36.3%)" /> });
        },
        onError: (e) => {
             toast.error(`Ошибка связи с LLM: ${e.message}`, { icon: <AlertCircle color="hsl(0 84.2% 60.2%)" /> });
        }
    });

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

            {/* Кнопка проверки соединения с LLM */}
            <div style={{ display: 'flex', justifyContent: 'flex-end', marginTop: '-0.5rem', marginBottom: '0.5rem' }}>
                <button
                    onClick={() => testLlmMutation.mutate()}
                    disabled={testLlmMutation.isPending}
                    style={{
                        display: 'flex',
                        alignItems: 'center',
                        gap: '0.5rem',
                        padding: '0.4rem 0.8rem',
                        backgroundColor: 'hsl(var(--secondary))',
                        border: '1px solid hsl(var(--border))',
                        borderRadius: 'var(--radius)',
                        color: 'hsl(var(--muted-foreground))',
                        fontSize: '0.8rem',
                        fontWeight: 500,
                        cursor: testLlmMutation.isPending ? 'not-allowed' : 'pointer',
                    }}
                >
                    {testLlmMutation.isPending ? <Loader2 size={14} className="animate-spin" /> : <Link size={14} />}
                    {testLlmMutation.isPending ? 'Проверка...' : 'Проверить доступность'}
                </button>
            </div>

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
