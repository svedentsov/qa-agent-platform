import { MutableRefObject, RefObject, useCallback } from 'react';
import { AgentDefinition, KnowledgePage } from '@/types';
import { isCustomAgentDefinition } from '@/features/agents/customAgents';
import { UserPrompt } from '@/features/prompts/types';
import { insertAutocompleteTriggerAtSelection } from './chatInputEditorDom';
import { useAutocompleteMenu } from './useAutocompleteMenu';

type AutocompleteTriggerRef = MutableRefObject<{ node: Text; triggerChar: '/' | '@' } | null>;

interface UseChatInputAutocompleteMenusProps {
    agents: AgentDefinition[];
    pages: KnowledgePage[];
    promptItems: UserPrompt[];
    editorRef: RefObject<HTMLDivElement>;
    isLoading: boolean;
    programmaticAutocompleteTriggerRef: AutocompleteTriggerRef;
    focusEditorEnd: () => void;
    onPromptSelected: (prompt: UserPrompt) => void;
}

const createAgentLozenge = (agent: AgentDefinition) => {
    const span = document.createElement('span');
    span.className = 'agent-lozenge';
    span.textContent = `/${agent.name}`;
    span.contentEditable = 'false';
    span.dataset.agent = agent.name;
    if (isCustomAgentDefinition(agent)) {
        span.dataset.customAgentId = agent.customAgentId;
    }
    return span;
};

const createKnowledgeLozenge = (page: KnowledgePage) => {
    const span = document.createElement('span');
    span.className = 'knowledge-lozenge';
    span.textContent = `@${page.title}`;
    span.contentEditable = 'false';
    span.dataset.pageId = page.id;
    return span;
};

export function useChatInputAutocompleteMenus({
    agents,
    pages,
    promptItems,
    editorRef,
    isLoading,
    programmaticAutocompleteTriggerRef,
    focusEditorEnd,
    onPromptSelected,
}: UseChatInputAutocompleteMenusProps) {
    const clearProgrammaticAutocompleteTrigger = useCallback((triggerChar?: '/' | '@') => {
        const editor = editorRef.current;
        const trigger = programmaticAutocompleteTriggerRef.current;

        if (!trigger || (triggerChar && trigger.triggerChar !== triggerChar)) {
            return;
        }

        if (trigger.node.parentNode) {
            trigger.node.parentNode.removeChild(trigger.node);
            editor?.dispatchEvent(new InputEvent('input', { bubbles: true }));
        }

        programmaticAutocompleteTriggerRef.current = null;
        focusEditorEnd();
    }, [editorRef, focusEditorEnd, programmaticAutocompleteTriggerRef]);

    const insertAutocompleteTrigger = useCallback((triggerChar: '/' | '@') => {
        const editor = editorRef.current;
        if (!editor || isLoading) return;

        const triggerNode = insertAutocompleteTriggerAtSelection(editor, triggerChar);
        if (triggerNode) {
            programmaticAutocompleteTriggerRef.current = { node: triggerNode, triggerChar };
        }
    }, [editorRef, isLoading, programmaticAutocompleteTriggerRef]);

    const agentMenu = useAutocompleteMenu<AgentDefinition>({
        triggerChar: '/',
        items: agents,
        editorRef,
        filterFn: (agent, query) => agent.name.toLowerCase().includes(query.toLowerCase()),
        onSelect: (agent) => {
            agentMenu.insertElement(() => createAgentLozenge(agent));
            programmaticAutocompleteTriggerRef.current = null;
        },
    });

    const knowledgeMenu = useAutocompleteMenu<KnowledgePage>({
        triggerChar: '@',
        items: pages,
        editorRef,
        filterFn: (page, query) => page.title.toLowerCase().includes(query.toLowerCase()),
        onSelect: (page) => {
            knowledgeMenu.insertElement(() => createKnowledgeLozenge(page));
            programmaticAutocompleteTriggerRef.current = null;
        },
    });

    const promptMenu = useAutocompleteMenu<UserPrompt>({
        triggerChar: '#',
        items: promptItems,
        editorRef,
        filterFn: (prompt, query) => {
            const normalizedQuery = query.toLowerCase();
            return [
                prompt.name,
                prompt.description,
                prompt.categoryName,
                prompt.content,
            ].some(value => value?.toLowerCase().includes(normalizedQuery));
        },
        onSelect: onPromptSelected,
    });

    const selectAgent = (agent: AgentDefinition) => {
        agentMenu.insertElement(() => createAgentLozenge(agent));
        programmaticAutocompleteTriggerRef.current = null;
    };

    const selectPage = (page: KnowledgePage) => {
        knowledgeMenu.insertElement(() => createKnowledgeLozenge(page));
        programmaticAutocompleteTriggerRef.current = null;
    };

    return {
        agentMenu,
        knowledgeMenu,
        promptMenu,
        clearProgrammaticAutocompleteTrigger,
        openAgentMenu: () => insertAutocompleteTrigger('/'),
        openKnowledgeMenu: () => insertAutocompleteTrigger('@'),
        selectAgent,
        selectPage,
    };
}
