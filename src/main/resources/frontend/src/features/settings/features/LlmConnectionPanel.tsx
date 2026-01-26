import React, { useState, useEffect } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Loader2, Link, CheckCircle, AlertCircle, RefreshCw } from 'lucide-react';
import { api } from '@/api';
import { useSystemSettings } from '../hooks/useSystemSettings';
import { SettingRow } from '../composites/SettingRow';
import { SettingInput, SettingSelect } from '../primitives/Inputs';

// Описание ролей для UI
const CAPABILITIES = [
    {
        id: 'FASTEST',
        label: 'Fastest (Скорость)',
        description: 'Для простых задач: HyDE, классификация, проверка промптов. Рекомендуется: phi3, gemma:2b.'
    },
    {
        id: 'FAST_RELIABLE',
        label: 'Fast & Reliable (Маршрутизация)',
        description: 'Для задач средней сложности, требующих JSON-вывода: Router, Keyword Extraction. Рекомендуется: mistral, llama3:8b.'
    },
    {
        id: 'BALANCED',
        label: 'Balanced (RAG & Chat)',
        description: 'Основная "рабочая лошадка" для генерации ответов и сложных рассуждений. Рекомендуется: llama3, openhermes.'
    },
    {
        id: 'VISION',
        label: 'Vision (Мультимодальность)',
        description: 'Для задач, требующих анализа изображений или сложного визуального контекста. Рекомендуется: llava.'
    },
];

/**
 * Организм: Панель настройки подключения к LLM и назначения моделей.
 */
export const LlmConnectionPanel = () => {
    const { settings, isLoading, updateSetting } = useSystemSettings();

    // Загружаем список доступных моделей из Ollama
    const { data: models = [], isLoading: isModelsLoading, refetch: refetchModels } = useQuery({
        queryKey: ['models'],
        queryFn: api.getModels,
        staleTime: 1000 * 60 * 5 // 5 минут
    });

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

    const testLlmMutation = useMutation({
        mutationFn: api.checkLlmHealth,
        onSuccess: () => {
             toast.success('Связь с LLM установлена успешно!', { icon: <CheckCircle color="hsl(142.1 76.2% 36.3%)" /> });
             refetchModels(); // Обновляем список моделей после успешного коннекта
        },
        onError: (e: any) => {
             toast.error(`Ошибка связи с LLM: ${e.message}`, { icon: <AlertCircle color="hsl(0 84.2% 60.2%)" /> });
        }
    });

    if (isLoading || !settings) return <p>Загрузка...</p>;

    // Опции для селекта
    const modelOptions = models.map(m => ({ value: m.name, label: m.name }));
    // Добавляем опцию "не выбрано" или fallback, если список пуст
    if (modelOptions.length === 0) {
        modelOptions.push({ value: '', label: 'Нет доступных моделей (проверьте Ollama)' });
    }

    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '2rem' }}>

            {/* СЕКЦИЯ 1: ПОДКЛЮЧЕНИЕ */}
            <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
                <h3 style={{ fontSize: '1rem', fontWeight: 600, margin: 0, color: 'hsl(var(--foreground))' }}>
                    Подключение к Ollama
                </h3>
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

                <div style={{ display: 'flex', justifyContent: 'flex-end', marginTop: '-0.5rem' }}>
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
            </div>

            {/* СЕКЦИЯ 2: НАЗНАЧЕНИЕ МОДЕЛЕЙ */}
            <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                    <h3 style={{ fontSize: '1rem', fontWeight: 600, margin: 0, color: 'hsl(var(--foreground))' }}>
                        Назначение Ролей Моделей
                    </h3>
                    <button
                        onClick={() => refetchModels()}
                        title="Обновить список моделей"
                        style={{ background: 'none', border: 'none', cursor: 'pointer', color: 'hsl(var(--muted-foreground))' }}
                    >
                        <RefreshCw size={16} className={isModelsLoading ? 'animate-spin' : ''} />
                    </button>
                </div>

                {CAPABILITIES.map(cap => {
                    const settingKey = `app.llm.models.${cap.id}`;
                    // Значение из настроек или дефолтное "llama3" (если настройки пусты)
                    // Важно: на бэкенде есть свои дефолты в YAML, но фронт может их не знать,
                    // если они не прилетели в getAllSettings. Обычно settings содержит мерж.
                    const currentValue = settings[settingKey] || '';

                    return (
                        <SettingRow
                            key={cap.id}
                            label={cap.label}
                            description={cap.description}
                            settingKey={settingKey}
                        >
                            <SettingSelect
                                value={currentValue}
                                onChange={(e) => updateSetting(settingKey, e.target.value)}
                                disabled={isModelsLoading || models.length === 0}
                            >
                                <option value="" disabled>Выберите модель...</option>
                                {models.map(m => (
                                    <option key={m.name} value={m.name}>{m.name}</option>
                                ))}
                            </SettingSelect>
                        </SettingRow>
                    );
                })}
            </div>

            {/* СЕКЦИЯ 3: ПАРАМЕТРЫ ГЕНЕРАЦИИ */}
            <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
                 <h3 style={{ fontSize: '1rem', fontWeight: 600, margin: 0, color: 'hsl(var(--foreground))' }}>
                    Общие Параметры Генерации
                </h3>
                <SettingRow
                    label="Temperature"
                    description="Степень креативности (0.0 - строгий, 1.0 - творческий)."
                    settingKey="spring.ai.ollama.chat.options.temperature"
                >
                    <BufferedInput
                        type="number"
                        step="0.1"
                        min="0"
                        max="1"
                        value={settings['spring.ai.ollama.chat.options.temperature'] || '0.7'}
                        onCommit={(val) => updateSetting('spring.ai.ollama.chat.options.temperature', val)}
                    />
                </SettingRow>
                 <SettingRow
                    label="Embedding Model"
                    description="Модель для векторизации (используется при индексации)."
                    settingKey="spring.ai.ollama.embedding.options.model"
                >
                    <SettingSelect
                        value={settings['spring.ai.ollama.embedding.options.model'] || ''}
                        onChange={(e) => updateSetting('spring.ai.ollama.embedding.options.model', e.target.value)}
                        disabled={isModelsLoading || models.length === 0}
                    >
                         <option value="" disabled>Выберите модель...</option>
                         {models.map(m => (
                            <option key={m.name} value={m.name}>{m.name}</option>
                         ))}
                    </SettingSelect>
                </SettingRow>
            </div>
        </div>
    );
};
