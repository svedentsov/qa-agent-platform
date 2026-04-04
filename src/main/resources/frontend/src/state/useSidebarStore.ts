import { create } from 'zustand';
import { persist } from 'zustand/middleware';

interface SidebarState {
    isCollapsed: boolean;
    toggle: () => void;
    collapse: () => void;
    expand: () => void;
}

export const useSidebarStore = create<SidebarState>()(
    persist(
        (set) => ({
            isCollapsed: false,
            toggle: () => set((state) => ({ isCollapsed: !state.isCollapsed })),
            collapse: () => set({ isCollapsed: true }),
            expand: () => set({ isCollapsed: false }),
        }),
        {
            name: 'sidebar-state',
        }
    )
);

// Функция для синхронизации CSS-класса на html элементе
export const syncSidebarClass = (isCollapsed: boolean) => {
    if (isCollapsed) {
        document.documentElement.classList.add('sidebar-collapsed');
    } else {
        document.documentElement.classList.remove('sidebar-collapsed');
    }
};