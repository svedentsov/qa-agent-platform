import { create } from 'zustand';

interface SettingsDialogState {
  isOpen: boolean;
  openSettings: () => void;
  closeSettings: () => void;
}

export const useSettingsDialogStore = create<SettingsDialogState>((set) => ({
  isOpen: false,
  openSettings: () => set({ isOpen: true }),
  closeSettings: () => set({ isOpen: false }),
}));
