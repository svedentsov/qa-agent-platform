import { create } from 'zustand';

interface ScrollPositionState {
  positions: Map<string, number>;
  setScrollPosition: (sessionId: string, position: number) => void;
  getScrollPosition: (sessionId: string) => number | undefined;
}

export const useScrollPositionStore = create<ScrollPositionState>((set, get) => ({
  positions: new Map(),

  setScrollPosition: (sessionId, position) => set(state => {
    const newPositions = new Map(state.positions);
    newPositions.set(sessionId, position);
    return { positions: newPositions };
  }),

  getScrollPosition: (sessionId) => {
    return get().positions.get(sessionId);
  },
}));
