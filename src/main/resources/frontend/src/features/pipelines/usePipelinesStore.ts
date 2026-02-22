import { create } from 'zustand';
import { PipelineDefinition, AgentResult } from '../../types';
import { api } from '../../api';

interface PipelinesState {
    pipelines: PipelineDefinition[];
    selectedPipeline: PipelineDefinition | null;
    pipelineStructure: string[][] | null;
    isLoading: boolean;
    error: Error | null;
    searchTerm: string;
    runResult: AgentResult | null;
    isRunning: boolean;

    fetchPipelines: () => Promise<void>;
    fetchPipelineStructure: (name: string) => Promise<void>;
    selectPipeline: (pipeline: PipelineDefinition | null) => void;
    setSearchTerm: (term: string) => void;
    runPipeline: (name: string, args: Record<string, any>) => Promise<void>;
    reset: () => void;
}

export const usePipelinesStore = create<PipelinesState>((set, get) => ({
    pipelines: [],
    selectedPipeline: null,
    pipelineStructure: null,
    isLoading: false,
    error: null,
    searchTerm: '',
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
            const response = await api.get<{ data: string[][] }>(`/pipelines/${name}/structure`);
            set({ pipelineStructure: response.data });
        } catch (error) {
            console.error('Failed to fetch pipeline structure:', error);
        }
    },

    selectPipeline: (pipeline) => set({ 
        selectedPipeline: pipeline, 
        pipelineStructure: null,
        runResult: null 
    }),

    setSearchTerm: (term) => set({ searchTerm: term }),

    runPipeline: async (name: string, args: Record<string, any>) => {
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
        pipelineStructure: null,
        isLoading: false,
        error: null,
        searchTerm: '',
        runResult: null,
        isRunning: false
    })
}));