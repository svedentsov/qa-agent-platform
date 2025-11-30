import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '@/api';

export function useSystemSettings() {
    const queryClient = useQueryClient();

    const { data: settings, isLoading } = useQuery({
        queryKey: ['systemSettings'],
        queryFn: api.getSystemSettings,
    });

    const updateMutation = useMutation({
        mutationFn: (vars: { key: string; value: string }) => api.updateSystemSetting(vars.key, vars.value),
        onSuccess: () => {
            toast.success('Настройка обновлена');
            queryClient.invalidateQueries({ queryKey: ['systemSettings'] });
        },
        onError: (e: Error) => toast.error(`Ошибка: ${e.message}`),
    });

    const updateSetting = (key: string, value: string) => {
        updateMutation.mutate({ key, value });
    };

    return { settings, isLoading, updateSetting, isUpdating: updateMutation.isPending };
}
