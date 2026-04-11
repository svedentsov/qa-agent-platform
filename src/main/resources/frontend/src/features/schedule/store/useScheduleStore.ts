import { create } from 'zustand';
import { JobStatus, JobTriggerType } from '../types/schedule.types';

interface ScheduleState {
  selectedJobId: number | null;
  setSelectedJobId: (id: number | null) => void;
  searchTerm: string;
  setSearchTerm: (term: string) => void;
  statusFilter: JobStatus | null;
  setStatusFilter: (status: JobStatus | null) => void;
  triggerTypeFilter: JobTriggerType | null;
  setTriggerTypeFilter: (type: JobTriggerType | null) => void;
}

export const useScheduleStore = create<ScheduleState>((set) => ({
  selectedJobId: null,
  setSelectedJobId: (id) => set({ selectedJobId: id }),
  searchTerm: '',
  setSearchTerm: (term) => set({ searchTerm: term }),
  statusFilter: null,
  setStatusFilter: (status) => set({ statusFilter: status }),
  triggerTypeFilter: null,
  setTriggerTypeFilter: (type) => set({ triggerTypeFilter: type }),
}));