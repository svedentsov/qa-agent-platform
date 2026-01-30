import { create } from 'zustand';

interface FileSelectionState {
  selections: Map<string, Set<string>>;
  toggleSelection: (sessionId: string, fileId: string) => void;
  clearSelection: (sessionId: string) => void;
  getSelectedIds: (sessionId: string) => Set<string>;
}

export const useFileSelectionStore = create<FileSelectionState>((set, get) => ({
  selections: new Map(),

  toggleSelection: (sessionId, fileId) => set(state => {
    const newSelections = new Map(state.selections);
    const sessionSelection = new Set(newSelections.get(sessionId) || []);
    if (sessionSelection.has(fileId)) {
      sessionSelection.delete(fileId);
    } else {
      sessionSelection.add(fileId);
    }
    newSelections.set(sessionId, sessionSelection);
    return { selections: newSelections };
  }),

  clearSelection: (sessionId) => set(state => {
    const newSelections = new Map(state.selections);
    newSelections.delete(sessionId);
    return { selections: newSelections };
  }),

  getSelectedIds: (sessionId) => {
    return get().selections.get(sessionId) || new Set();
  }
}));
