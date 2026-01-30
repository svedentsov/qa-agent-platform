import { useSettingsContext } from '../SettingsContext';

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
        updateSetting: updateLocalSetting,
        isUpdating: isSaving
    };
}
