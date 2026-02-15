import { create } from 'zustand';
import { persist } from 'zustand/middleware';
import { OllamaModel } from '../../types';
import { ModelsState, ModelsActions } from './types';

type ModelsStore = ModelsState & ModelsActions;

export const useModelsStore = create<ModelsStore>()(
    persist(
        (set) => ({
            models: [],
            isPulling: false,
            pullProgress: null,
            searchTerm: '',
            activePullTaskId: null,

            setModels: (models) => set({ models }),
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
