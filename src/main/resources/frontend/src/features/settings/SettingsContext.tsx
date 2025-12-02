import React, { createContext, useContext, useState, useEffect, ReactNode, useMemo } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api, SystemSettingsMap } from '../../api';

interface SettingsContextType {
    settings: SystemSettingsMap; // Текущее состояние (черновик)
    isLoading: boolean;
    isSaving: boolean;
    isDirty: boolean;
    /** Обновляет значение в локальном черновике без отправки на сервер */
    updateLocalSetting: (key: string, value: string) => void;
    /** Отправляет все изменения на сервер */
    saveChanges: () => void;
    /** Сбрасывает черновик к состоянию сервера */
    cancelChanges: () => void;
}

const SettingsContext = createContext<SettingsContextType | null>(null);

export const SettingsProvider = ({ children }: { children: ReactNode }) => {
    const queryClient = useQueryClient();
    // draftSettings хранит текущие значения инпутов
    const [draftSettings, setDraftSettings] = useState<SystemSettingsMap>({});
    // isDirty вычисляется при каждом изменении
    const [isDirty, setIsDirty] = useState(false);

    // 1. Загрузка данных с сервера
    const { data: serverSettings, isLoading } = useQuery({
        queryKey: ['systemSettings'],
        queryFn: api.getSystemSettings,
        // Важно: не кешируем агрессивно, чтобы при маунте всегда иметь свежий "оригинал"
        staleTime: 0,
    });

    // 2. При получении данных с сервера инициализируем черновик
    useEffect(() => {
        if (serverSettings) {
            setDraftSettings(serverSettings);
            setIsDirty(false);
        }
    }, [serverSettings]);

    // 3. Мутация для сохранения изменений
    const saveMutation = useMutation({
        mutationFn: async (changes: SystemSettingsMap) => {
            // Отправляем все измененные ключи параллельно
            const promises = Object.entries(changes).map(([key, value]) =>
                api.updateSystemSetting(key, value)
            );
            await Promise.all(promises);
        },
        onSuccess: () => {
            toast.success('Настройки успешно сохранены');
            // Инвалидация заставит React Query перекачать данные,
            // что триггернет useEffect выше и сбросит isDirty в false
            queryClient.invalidateQueries({ queryKey: ['systemSettings'] });
        },
        onError: (e: Error) => {
            toast.error(`Ошибка сохранения: ${e.message}`);
        }
    });

    // 4. Локальное обновление значения
    const updateLocalSetting = (key: string, value: string) => {
        if (!serverSettings) return;

        setDraftSettings(prev => {
            const newState = { ...prev, [key]: value };

            // Проверяем, есть ли отличия от оригинала
            const hasChanges = Object.keys(newState).some(
                k => newState[k] !== serverSettings[k]
            );

            setIsDirty(hasChanges);
            return newState;
        });
    };

    // 5. Сохранение
    const saveChanges = () => {
        if (!serverSettings) return;

        // Вычисляем дифф: только то, что реально изменилось
        const changes: SystemSettingsMap = {};
        Object.keys(draftSettings).forEach(key => {
            if (draftSettings[key] !== serverSettings[key]) {
                changes[key] = draftSettings[key];
            }
        });

        if (Object.keys(changes).length > 0) {
            saveMutation.mutate(changes);
        } else {
            setIsDirty(false);
        }
    };

    // 6. Отмена
    const cancelChanges = () => {
        if (serverSettings) {
            setDraftSettings(serverSettings);
            setIsDirty(false);
            toast('Изменения отменены', { icon: '↩️' });
        }
    };

    const value = useMemo(() => ({
        settings: draftSettings,
        isLoading,
        isSaving: saveMutation.isPending,
        isDirty,
        updateLocalSetting,
        saveChanges,
        cancelChanges
    }), [draftSettings, isLoading, saveMutation.isPending, isDirty]);

    return (
        <SettingsContext.Provider value={value}>
            {children}
        </SettingsContext.Provider>
    );
};

export const useSettingsContext = () => {
    const context = useContext(SettingsContext);
    if (!context) {
        throw new Error('useSettingsContext must be used within a SettingsProvider');
    }
    return context;
};
