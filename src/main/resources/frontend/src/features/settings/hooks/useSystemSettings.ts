import { useSettingsContext } from '../SettingsContext';

/**
 * Хук-адаптер для доступа к настройкам через контекст.
 * Позволяет панелям настроек (Features) работать с локальным черновиком.
 */
export function useSystemSettings() {
    const {
        settings,
        isLoading,
        updateLocalSetting,
        isSaving
    } = useSettingsContext();

    return {
        settings,
        isLoading,
        // Интерфейс остается прежним: updateSetting, но теперь это обновляет только UI
        updateSetting: updateLocalSetting,
        isUpdating: isSaving
    };
}
