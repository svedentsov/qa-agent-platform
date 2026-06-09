/**
 * Knowledge feature - единая точка входа
 */

// Types
export * from './types';
export { useKnowledgeStore } from './store/useKnowledgeStore';

// API
export * as knowledgeApi from './api/knowledgeApi';

// Hooks
export { useKnowledgeBase } from './hooks/useKnowledgeBase';
export { useFileUpload } from './hooks/useFileUpload';
export { useFileManagerStore } from './hooks/useFileManagerStore';
export { useKnowledgeEditor } from './hooks/useKnowledgeEditor';

// Components
export { KnowledgeConfigPanel } from './components/KnowledgeConfigPanel';
export { KnowledgeEditor, EditorToolbar, theme as editorTheme, MARKDOWN_TRANSFORMERS } from './components/editor';

// Pages
export { KnowledgeBasePage } from './pages/KnowledgeBasePage';
export { default as KnowledgeEditorPage } from './pages/KnowledgeEditorPage';
export { default as KnowledgeDecompositionRunHistoryPage } from './pages/KnowledgeDecompositionRunHistoryPage';
export { default as KnowledgeDecompositionCategoriesPage } from './pages/KnowledgeDecompositionCategoriesPage';
export { default as KnowledgeDecompositionProfilesPage } from './pages/KnowledgeDecompositionProfilesPage';
export { default as KnowledgeArtifactAgentsPage } from './pages/KnowledgeArtifactAgentsPage';
