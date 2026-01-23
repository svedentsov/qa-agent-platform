import { useState, useEffect, useCallback, useMemo } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api, SystemSettingsMap } from '../../../api';

/**
 * Хук, инкапсулирующий логику управления системными настройками.
 * Реализует паттерн "Черновик" (Draft State) с отслеживанием изменений (Dirty Checking).
 */
export function useSettingsLogic() {
    const queryClient = useQueryClient();
    const [draftSettings, setDraftSettings] = useState<SystemSettingsMap>({});
    const [isDirty, setIsDirty] = useState(false);

    // 1. Загрузка данных с сервера
    const { data: serverSettings, isLoading } = useQuery({
        queryKey: ['systemSettings'],
        queryFn: api.getSystemSettings,
        // Важно: не кешируем агрессивно при маунте, чтобы иметь актуальный эталон
        staleTime: 0,
    });

    // 2. Инициализация черновика при получении данных
    useEffect(() => {
        if (serverSettings) {
            setDraftSettings(serverSettings);
            setIsDirty(false);
        }
    }, [serverSettings]);

    // 3. Мутация для сохранения
    const saveMutation = useMutation({
        mutationFn: async (changes: SystemSettingsMap) => {
            const promises = Object.entries(changes).map(([key, value]) =>
                api.updateSystemSetting(key, value)
            );
            await Promise.all(promises);
        },
        onSuccess: () => {
            toast.success('Настройки успешно сохранены');
            queryClient.invalidateQueries({ queryKey: ['systemSettings'] });
        },
        onError: (e: Error) => {
            toast.error(`Ошибка сохранения: ${e.message}`);
        }
    });

    // 4. Локальное обновление значения (Business Logic)
    const updateLocalSetting = useCallback((key: string, value: string) => {
        if (!serverSettings) return;

        setDraftSettings(prev => {
            const newState = { ...prev, [key]: value };
            // Dirty checking: сравниваем каждый ключ с оригиналом
            const hasChanges = Object.keys(newState).some(
                k => newState[k] !== serverSettings[k]
            );
            setIsDirty(hasChanges);
            return newState;
        });
    }, [serverSettings]);

    // 5. Сохранение изменений
    const saveChanges = useCallback(() => {
        if (!serverSettings) return;

        // Вычисляем дифф: отправляем только то, что реально изменилось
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
    }, [draftSettings, serverSettings, saveMutation]);

    // 6. Отмена изменений
    const cancelChanges = useCallback(() => {
        if (serverSettings) {
            setDraftSettings(serverSettings);
            setIsDirty(false);
            toast('Изменения отменены', { icon: '↩️' });
        }
    }, [serverSettings]);

    return useMemo(() => ({
        settings: draftSettings,
        isLoading,
        isSaving: saveMutation.isPending,
        isDirty,
        updateLocalSetting,
        saveChanges,
        cancelChanges
    }), [draftSettings, isLoading, saveMutation.isPending, isDirty, updateLocalSetting, saveChanges, cancelChanges]);
}
