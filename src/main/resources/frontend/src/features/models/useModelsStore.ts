import { create } from 'zustand';
import { persist } from 'zustand/middleware';
import { OllamaModel } from '../../types';

interface ModelsState {
    models: OllamaModel[];
    isPulling: boolean;
    pullProgress: string | null;
    searchTerm: string;
    activePullTaskId: string | null;

    setModels: (models: OllamaModel[]) => void;
    setPullState: (isPulling: boolean, progress: string | null) => void;
    setSearchTerm: (term: string) => void;
    setActivePullTaskId: (taskId: string | null) => void;
}

export const useModelsStore = create<ModelsState>()(
    persist(
        (set) => ({
            models: [],
            // selectedModel удален
            isPulling: false,
            pullProgress: null,
            searchTerm: '',
            activePullTaskId: null,

            setModels: (models) => set({ models }),
            // selectModel удален
            setPullState: (isPulling, progress) => set({ isPulling, pullProgress: progress }),
            setSearchTerm: (term) => set({ searchTerm: term }),
            setActivePullTaskId: (taskId) => set({ activePullTaskId: taskId }),
        }),
        {
            name: 'models-store',
            partialize: (state) => ({
                activePullTaskId: state.activePullTaskId,
                isPulling: state.isPulling,
                pullProgress: state.pullProgress
            }),
        }
    )
);
