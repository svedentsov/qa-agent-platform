import { create } from 'zustand';
import type { AgentRuntimeJsonObject } from '../../types';
import type { AgentResult } from '../agents/types';
import type { PipelineDefinition } from './types/pipelineApiTypes';
import { api } from '../../api';

type PipelineStatus = 'ALL' | 'COMPLETED' | 'FAILED' | 'RUNNING' | 'PENDING';

interface PipelinesState {
    pipelines: PipelineDefinition[];
    selectedPipeline: PipelineDefinition | null;
    detailPanelPipeline: PipelineDefinition | null;
    pipelineStructure: string[][] | null;
    isLoading: boolean;
    error: Error | null;
    searchTerm: string;
    statusFilter: PipelineStatus;
    runResult: AgentResult | null;
    isRunning: boolean;

    fetchPipelines: () => Promise<void>;
    fetchPipelineStructure: (name: string) => Promise<void>;
    selectPipeline: (pipeline: PipelineDefinition | null) => void;
    openDetailPanel: (pipeline: PipelineDefinition | null) => void;
    setSearchTerm: (term: string) => void;
    setStatusFilter: (status: PipelineStatus) => void;
    runPipeline: (name: string, args: AgentRuntimeJsonObject) => Promise<void>;
    reset: () => void;
}

export const usePipelinesStore = create<PipelinesState>((set, get) => ({
    pipelines: [],
    selectedPipeline: null,
    detailPanelPipeline: null,
    pipelineStructure: null,
    isLoading: false,
    error: null,
    searchTerm: '',
    statusFilter: 'ALL',
    runResult: null,
    isRunning: false,

    fetchPipelines: async () => {
        set({ isLoading: true, error: null });
        try {
            const pipelines = await api.getPipelines();
            set({ pipelines, isLoading: false });
        } catch (error) {
            set({ error: error as Error, isLoading: false });
        }
    },

    fetchPipelineStructure: async (name: string) => {
        try {
            const response = await api.get<string[][]>(`/pipelines/${name}/structure`);
            set({ pipelineStructure: response.data });
        } catch (error) {
            console.error('Не удалось загрузить структуру пайплайна:', error);
        }
    },

    selectPipeline: (pipeline) => set({ 
        selectedPipeline: pipeline, 
        pipelineStructure: null,
        runResult: null 
    }),

    openDetailPanel: (pipeline) => set({ 
        detailPanelPipeline: pipeline,
        runResult: null 
    }),

    setSearchTerm: (term) => set({ searchTerm: term }),

    setStatusFilter: (status) => set({ statusFilter: status }),

    runPipeline: async (name: string, args: AgentRuntimeJsonObject) => {
        set({ isRunning: true, runResult: null, error: null });
        try {
            const result = await api.runPipeline(name, args);
            set({ runResult: result, isRunning: false });
        } catch (error) {
            set({ error: error as Error, isRunning: false });
        }
    },

    reset: () => set({
        pipelines: [],
        selectedPipeline: null,
        detailPanelPipeline: null,
        pipelineStructure: null,
        isLoading: false,
        error: null,
        searchTerm: '',
        statusFilter: 'ALL',
        runResult: null,
        isRunning: false
    })
}));

export const useFilteredPipelines = () => {
    const pipelines = usePipelinesStore((state) => state.pipelines);
    const searchTerm = usePipelinesStore((state) => state.searchTerm);
    const isLoading = usePipelinesStore((state) => state.isLoading);
    const error = usePipelinesStore((state) => state.error);

    const filtered = pipelines.filter((pipeline) => {
        const matchesSearch = searchTerm
            ? pipeline.name.toLowerCase().includes(searchTerm.toLowerCase()) ||
              (pipeline.description?.toLowerCase().includes(searchTerm.toLowerCase()) ?? false)
            : true;

        return matchesSearch;
    });

    return {
        filteredPipelines: filtered,
        isLoading,
        error,
        isAnyFilterActive: searchTerm !== ''
    };
};
