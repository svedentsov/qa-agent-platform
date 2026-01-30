import { useState, useEffect, useCallback, useMemo } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api, SystemSettingsMap } from '../../../api';

export function useSettingsLogic() {
    const queryClient = useQueryClient();
    const [draftSettings, setDraftSettings] = useState<SystemSettingsMap>({});
    const [isDirty, setIsDirty] = useState(false);

    const { data: serverSettings, isLoading } = useQuery({
        queryKey: ['systemSettings'],
        queryFn: api.getSystemSettings,
        staleTime: 0,
    });

    useEffect(() => {
        if (serverSettings) {
            setDraftSettings(serverSettings);
            setIsDirty(false);
        }
    }, [serverSettings]);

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

    const updateLocalSetting = useCallback((key: string, value: string) => {
        if (!serverSettings) return;

        setDraftSettings(prev => {
            const newState = { ...prev, [key]: value };
            const hasChanges = Object.keys(newState).some(
                k => newState[k] !== serverSettings[k]
            );
            setIsDirty(hasChanges);
            return newState;
        });
    }, [serverSettings]);

    const saveChanges = useCallback(() => {
        if (!serverSettings) return;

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
