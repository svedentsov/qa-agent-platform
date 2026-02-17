/**
 * Knowledge feature - единая точка входа
 */

// Types
export * from './types';
export * from './types/collection.types';
export { useKnowledgeStore } from './store/useKnowledgeStore';

// API
export * as knowledgeApi from './api/knowledgeApi';

// Hooks
export { useKnowledgeBase } from './hooks/useKnowledgeBase';
export { useFileUpload } from './hooks/useFileUpload';
export { useFileManagerStore } from './hooks/useFileManagerStore';

// Components
export { KnowledgePageToolbar } from './components/KnowledgePageToolbar';
export { KnowledgeConfigPanel } from './components/KnowledgeConfigPanel';

// Pages
export { KnowledgeBasePage } from './pages/KnowledgeBasePage';
