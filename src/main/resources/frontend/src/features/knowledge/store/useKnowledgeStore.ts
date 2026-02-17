/**
 * Zustand store для управления состоянием раздела База знаний
 */
import { create } from 'zustand';

interface KnowledgeState {
  // Выбранная коллекция
  selectedCollectionId: string | null;
  setSelectedCollectionId: (id: string | null) => void;

  // Поиск коллекций в sidebar
  collectionSearchTerm: string;
  setCollectionSearchTerm: (term: string) => void;

  // Поиск элементов в основной области
  itemSearchTerm: string;
  setItemSearchTerm: (term: string) => void;

  // Состояние панели создания/редактирования коллекции
  isCollectionPanelOpen: boolean;
  setIsCollectionPanelOpen: (isOpen: boolean) => void;

  // Режим панели: создание или редактирование
  collectionPanelMode: 'create' | 'edit';
  setCollectionPanelMode: (mode: 'create' | 'edit') => void;

  // ID редактируемой коллекции
  editingCollectionId: string | null;
  setEditingCollectionId: (id: string | null) => void;

  // Drag and drop состояние
  isDragging: boolean;
  setIsDragging: (isDragging: boolean) => void;
}

export const useKnowledgeStore = create<KnowledgeState>((set) => ({
  // Выбранная коллекция
  selectedCollectionId: null,
  setSelectedCollectionId: (id) => set({ selectedCollectionId: id }),

  // Поиск коллекций
  collectionSearchTerm: '',
  setCollectionSearchTerm: (term) => set({ collectionSearchTerm: term }),

  // Поиск элементов
  itemSearchTerm: '',
  setItemSearchTerm: (term) => set({ itemSearchTerm: term }),

  // Панель коллекции
  isCollectionPanelOpen: false,
  setIsCollectionPanelOpen: (isOpen) => set({ isCollectionPanelOpen: isOpen }),

  collectionPanelMode: 'create',
  setCollectionPanelMode: (mode) => set({ collectionPanelMode: mode }),

  editingCollectionId: null,
  setEditingCollectionId: (id) => set({ editingCollectionId: id }),

  // Drag and drop
  isDragging: false,
  setIsDragging: (isDragging) => set({ isDragging }),
}));
