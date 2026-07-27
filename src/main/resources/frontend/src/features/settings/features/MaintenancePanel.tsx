import React from 'react';
import { useMutation } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '@/api';
import { SettingRow } from '../composites/SettingRow';
import { Trash2, Database, RotateCcw, Loader2 } from 'lucide-react';
import type { LucideIcon } from 'lucide-react';
import { confirmAction } from '@/components/confirmation/confirmAction';

const ActionButton = ({ 
    icon: Icon, 
    label, 
    onClick, 
    isLoading, 
    variant = 'default' 
}: { 
    icon: LucideIcon, label: string, onClick: () => void, isLoading: boolean, variant?: 'default' | 'destructive'
}) => {
    const baseStyle = {
        display: 'flex', alignItems: 'center', gap: '0.5rem', padding: '0.5rem 1rem',
        borderRadius: 'var(--radius)', border: '1px solid transparent', cursor: 'pointer',
        fontSize: '0.9rem', fontWeight: 500, transition: 'all 0.2s'
    };

    const variants = {
        default: { backgroundColor: 'hsl(var(--secondary))', color: 'hsl(var(--foreground))', borderColor: 'hsl(var(--border))' },
        destructive: { backgroundColor: 'hsl(var(--destructive) / 0.1)', color: 'hsl(var(--destructive))', borderColor: 'hsl(var(--destructive) / 0.2)' }
    };

    return (
        <button 
            onClick={onClick} 
            disabled={isLoading}
            style={{ ...baseStyle, ...variants[variant], opacity: isLoading ? 0.7 : 1 }}
        >
            {isLoading ? <Loader2 size={16} className="animate-spin" /> : <Icon size={16} />}
            {label}
        </button>
    );
};

export const MaintenancePanel = () => {
    
    const clearCache = useMutation({
        mutationFn: api.clearSemanticCache,
        onSuccess: () => toast.success('Семантический кэш успешно очищен'),
        onError: (e) => toast.error(`Ошибка: ${e.message}`)
    });

    const optimizeIndex = useMutation({
        mutationFn: api.triggerIndexOptimization,
        onSuccess: () => toast.success('Задача оптимизации запущена в фоне'),
        onError: (e) => toast.error(`Ошибка: ${e.message}`)
    });

    const factoryReset = useMutation({
        mutationFn: api.factoryResetSettings,
        onSuccess: () => { 
            toast.success('Настройки сброшены. Перезагрузка...'); 
            setTimeout(() => window.location.reload(), 1000);
        },
        onError: (e) => toast.error(`Ошибка: ${e.message}`)
    });

    return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
            <SettingRow 
                label="Семантический Кэш" 
                description="Удалить все закешированные ответы RAG. Полезно, если изменились документы или промпты."
            >
                <ActionButton 
                    icon={Trash2} 
                    label="Очистить кэш" 
                    onClick={() => clearCache.mutate()} 
                    isLoading={clearCache.isPending} 
                    variant="destructive"
                />
            </SettingRow>

            <SettingRow 
                label="Оптимизация Индекса" 
                description="Принудительный запуск VACUUM для pgvector и удаление осиротевших чанков."
            >
                <ActionButton 
                    icon={Database} 
                    label="Запустить оптимизацию" 
                    onClick={() => optimizeIndex.mutate()} 
                    isLoading={optimizeIndex.isPending} 
                />
            </SettingRow>

            <div style={{ borderTop: '1px solid hsl(var(--border))', margin: '1rem 0' }} />

            <SettingRow 
                label="Сброс настроек" 
                description="Вернуть все системные настройки к значениям из application.yml по умолчанию."
            >
                <ActionButton 
                    icon={RotateCcw} 
                    label="Factory Reset" 
                    onClick={async () => {
                        if (await confirmAction('Сбросить все настройки?')) factoryReset.mutate();
                    }}
                    isLoading={factoryReset.isPending} 
                    variant="destructive"
                />
            </SettingRow>
        </div>
    );
};
