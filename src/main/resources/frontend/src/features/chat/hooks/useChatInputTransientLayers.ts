import { useCallback, useEffect } from 'react';

interface TransientMenu {
    isActive: boolean;
    close: () => void;
}

interface UseChatInputTransientLayersProps {
    isPromptPickerOpen: boolean;
    promptMenu: TransientMenu;
    agentMenu: TransientMenu;
    knowledgeMenu: TransientMenu;
    closePromptPicker: () => void;
    clearProgrammaticPromptTrigger: () => void;
    clearProgrammaticAutocompleteTrigger: (triggerChar?: '/' | '@') => void;
}

export function useChatInputTransientLayers({
    isPromptPickerOpen,
    promptMenu,
    agentMenu,
    knowledgeMenu,
    closePromptPicker,
    clearProgrammaticPromptTrigger,
    clearProgrammaticAutocompleteTrigger,
}: UseChatInputTransientLayersProps) {
    const closeOpenTransientLayer = useCallback(() => {
        let handled = false;

        if (isPromptPickerOpen) {
            closePromptPicker();
            handled = true;
        }

        if (promptMenu.isActive) {
            promptMenu.close();
            clearProgrammaticPromptTrigger();
            handled = true;
        }

        if (agentMenu.isActive) {
            agentMenu.close();
            clearProgrammaticAutocompleteTrigger('/');
            handled = true;
        }

        if (knowledgeMenu.isActive) {
            knowledgeMenu.close();
            clearProgrammaticAutocompleteTrigger('@');
            handled = true;
        }

        return handled;
    }, [
        agentMenu,
        clearProgrammaticAutocompleteTrigger,
        clearProgrammaticPromptTrigger,
        closePromptPicker,
        isPromptPickerOpen,
        knowledgeMenu,
        promptMenu,
    ]);

    useEffect(() => {
        if (!isPromptPickerOpen && !promptMenu.isActive && !agentMenu.isActive && !knowledgeMenu.isActive) {
            return undefined;
        }

        const handleDocumentKeyDown = (event: globalThis.KeyboardEvent) => {
            if (event.key !== 'Escape') {
                return;
            }

            if (closeOpenTransientLayer()) {
                event.preventDefault();
                event.stopPropagation();
            }
        };

        document.addEventListener('keydown', handleDocumentKeyDown);
        return () => document.removeEventListener('keydown', handleDocumentKeyDown);
    }, [
        agentMenu.isActive,
        closeOpenTransientLayer,
        isPromptPickerOpen,
        knowledgeMenu.isActive,
        promptMenu.isActive,
    ]);

    return closeOpenTransientLayer;
}
