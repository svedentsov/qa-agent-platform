import React, { createContext, useContext, ReactNode } from 'react';
import { useSettingsLogic } from './hooks/useSettingsLogic';
import { SystemSettingsMap } from '../../api';

interface SettingsContextType {
    settings: SystemSettingsMap;
    isLoading: boolean;
    isSaving: boolean;
    isDirty: boolean;
    updateLocalSetting: (key: string, value: string) => void;
    saveChanges: () => void;
    cancelChanges: () => void;
}

const SettingsContext = createContext<SettingsContextType | null>(null);

/**
 * Провайдер контекста настроек.
 * Теперь он максимально прост и делегирует всю логику хуку useSettingsLogic.
 */
export const SettingsProvider = ({ children }: { children: ReactNode }) => {
    const settingsLogic = useSettingsLogic();

    return (
        <SettingsContext.Provider value={settingsLogic}>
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
