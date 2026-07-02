import type { AgentDefinition, ChatAgentMention } from '@/types';
import { isCustomAgentDefinition } from '@/features/agents/customAgents';
import type { MentionCounts } from './chatInputTypes';

export const getEditorText = (editor: HTMLElement): string => editor.innerText ?? editor.textContent ?? '';

export const getTrimmedEditorText = (editor: HTMLElement): string => getEditorText(editor).trim();

export const getTrimmedEditorTextWithoutKnowledgeMentions = (editor: HTMLElement): string => {
    const labels = Array.from(editor.querySelectorAll('.knowledge-lozenge'))
        .map(element => getEditorText(element as HTMLElement).trim())
        .filter(Boolean);

    if (labels.length === 0) {
        return getTrimmedEditorText(editor);
    }

    let text = getEditorText(editor);
    labels.forEach(label => {
        text = text.replace(label, ' ');
    });
    return text
        .replace(/\u00a0/g, ' ')
        .replace(/[ \t]{2,}/g, ' ')
        .trim();
};

export const setEditorPlainText = (editor: HTMLElement, text: string) => {
    editor.innerText = text;
    if (editor.textContent !== text) {
        editor.textContent = text;
    }
};

export const getMentionCounts = (editor: HTMLElement | null): MentionCounts => ({
    agentMentions: editor?.querySelectorAll('.agent-lozenge').length ?? 0,
    knowledgeMentions: editor?.querySelectorAll('.knowledge-lozenge').length ?? 0,
});

const escapeRegExp = (value: string): string => value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

export const normalizeTextWithAgentMentions = (editor: HTMLElement, text: string): string => {
    const registryAgentNames = Array.from(editor.querySelectorAll('.agent-lozenge'))
        .map(element => element as HTMLElement)
        .filter(element => !element.dataset.customAgentId)
        .map(element => element.dataset.agent)
        .filter((name): name is string => Boolean(name));

    if (registryAgentNames.length === 0) {
        return text;
    }

    const agentCommand = `/${registryAgentNames[0]}`;
    const normalizedText = text.replace(/\u00a0/g, ' ');
    const commandPattern = new RegExp(`${escapeRegExp(agentCommand)}(?=\\s|$)`, 'g');
    const message = normalizedText
        .replace(commandPattern, '')
        .replace(/[ \t]{2,}/g, ' ')
        .replace(/\n{3,}/g, '\n\n')
        .trim();

    return message ? `${agentCommand} ${message}` : agentCommand;
};

const toChatAgentMention = (agent: AgentDefinition): ChatAgentMention | null => {
    if (!isCustomAgentDefinition(agent)) {
        return null;
    }

    return {
        id: agent.customAgentId,
        name: agent.name,
        description: agent.description,
        prompt: agent.prompt,
        modelName: agent.modelName,
        skillIds: agent.skillIds ?? [],
        custom: true,
    };
};

export const getAgentMentions = (editor: HTMLElement | null, agents: AgentDefinition[]): ChatAgentMention[] => {
    if (!editor) {
        return [];
    }

    const byCustomId = new Map<string, AgentDefinition>();
    const byName = new Map<string, AgentDefinition>();
    agents.forEach((agent) => {
        if (isCustomAgentDefinition(agent)) {
            byCustomId.set(agent.customAgentId, agent);
        }
        byName.set(agent.name, agent);
    });

    return Array.from(editor.querySelectorAll('.agent-lozenge'))
        .map((element) => {
            const htmlElement = element as HTMLElement;
            const agent = htmlElement.dataset.customAgentId
                ? byCustomId.get(htmlElement.dataset.customAgentId)
                : byName.get(htmlElement.dataset.agent || '');
            return agent ? toChatAgentMention(agent) : null;
        })
        .filter((mention): mention is ChatAgentMention => Boolean(mention))
        .filter((mention, index, mentions) => mentions.findIndex((item) => item.id === mention.id) === index);
};

export const findLastTriggerTextNode = (root: HTMLElement, triggerChar: string): { node: Text; index: number } | null => {
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    let match: { node: Text; index: number } | null = null;
    let current = walker.nextNode();

    while (current) {
        const text = current.textContent || '';
        const index = text.lastIndexOf(triggerChar);
        if (index !== -1) {
            match = { node: current as Text, index };
        }
        current = walker.nextNode();
    }

    return match;
};

export const replaceCurrentTriggerWithTextAtSelection = (
    editor: HTMLElement,
    triggerChar: string,
    text: string,
    focusEditorEnd: () => void,
) => {
    const selection = window.getSelection();
    if (!selection || !selection.rangeCount) return;

    const range = selection.getRangeAt(0);
    const textNode = range.startContainer;

    if (textNode.nodeType === Node.TEXT_NODE) {
        const content = textNode.textContent || '';
        const lastTriggerIdx = content.lastIndexOf(triggerChar, range.startOffset - 1);

        if (lastTriggerIdx !== -1) {
            range.setStart(textNode, lastTriggerIdx);
            range.deleteContents();

            const renderedText = document.createTextNode(text);
            const spacer = document.createTextNode('\n');
            range.insertNode(renderedText);
            renderedText.after(spacer);

            const newRange = document.createRange();
            newRange.setStartAfter(spacer);
            newRange.collapse(true);
            selection.removeAllRanges();
            selection.addRange(newRange);
            editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
            return;
        }
    }

    const triggerMatch = findLastTriggerTextNode(editor, triggerChar);
    if (triggerMatch) {
        const triggerRange = document.createRange();
        triggerRange.setStart(triggerMatch.node, triggerMatch.index);
        triggerRange.setEnd(triggerMatch.node, triggerMatch.node.textContent?.length ?? triggerMatch.index + 1);
        triggerRange.deleteContents();

        const renderedText = document.createTextNode(text);
        const spacer = document.createTextNode('\n');
        triggerRange.insertNode(renderedText);
        renderedText.after(spacer);

        const newRange = document.createRange();
        newRange.setStartAfter(spacer);
        newRange.collapse(true);
        selection.removeAllRanges();
        selection.addRange(newRange);
        editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
        return;
    }

    focusEditorEnd();
    const appendSelection = window.getSelection();
    if (!appendSelection || !appendSelection.rangeCount) return;

    const appendRange = appendSelection.getRangeAt(0);
    const separator = getTrimmedEditorText(editor) ? '\n\n' : '';
    const appendedText = document.createTextNode(`${separator}${text}`);
    appendRange.insertNode(appendedText);
    appendRange.setStartAfter(appendedText);
    appendRange.collapse(true);
    appendSelection.removeAllRanges();
    appendSelection.addRange(appendRange);
    editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
};

export const replaceEditorTextAtEnd = (
    editor: HTMLElement,
    text: string,
    focusEditorEnd: () => void,
) => {
    setEditorPlainText(editor, text);
    focusEditorEnd();
    editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
};

export const insertAutocompleteTriggerAtSelection = (
    editor: HTMLElement,
    triggerChar: '/' | '@',
): Text | null => {
    editor.focus();
    const selection = window.getSelection();
    const range = document.createRange();
    const currentRange = selection?.rangeCount ? selection.getRangeAt(0) : null;

    if (currentRange && editor.contains(currentRange.commonAncestorContainer)) {
        range.setStart(currentRange.startContainer, currentRange.startOffset);
        range.setEnd(currentRange.endContainer, currentRange.endOffset);
    } else {
        range.selectNodeContents(editor);
        range.collapse(false);
    }

    const currentText = getEditorText(editor);
    const needsSeparator = currentText.length > 0 && !/\s$/.test(currentText);
    const triggerText = `${needsSeparator ? ' ' : ''}${triggerChar}`;
    const triggerNode = document.createTextNode(triggerText);

    range.deleteContents();
    range.insertNode(triggerNode);

    const nextRange = document.createRange();
    nextRange.setStart(triggerNode, triggerText.length);
    nextRange.collapse(true);
    selection?.removeAllRanges();
    selection?.addRange(nextRange);
    editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
    return triggerNode;
};

export const insertPlainTextAtSelection = (
    editor: HTMLElement,
    text: string,
    focusEditorEnd: () => void,
) => {
    if (!text) return;

    editor.focus();
    const selection = window.getSelection();
    const range = selection?.rangeCount ? selection.getRangeAt(0) : null;

    if (selection && range && editor.contains(range.commonAncestorContainer)) {
        range.deleteContents();
        const textNode = document.createTextNode(text);
        range.insertNode(textNode);
        range.setStartAfter(textNode);
        range.collapse(true);
        selection.removeAllRanges();
        selection.addRange(range);
    } else {
        editor.appendChild(document.createTextNode(text));
        focusEditorEnd();
    }

    editor.dispatchEvent(new InputEvent('input', { bubbles: true }));
};
