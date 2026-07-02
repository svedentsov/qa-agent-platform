import type { PromptVariable, UserPrompt } from '@/features/prompts/types';

const VARIABLE_PATTERN = /\{\{([^}]+)}}/g;

const variablesFromContent = (content: string): PromptVariable[] => {
    const names = Array.from(content.matchAll(VARIABLE_PATTERN))
        .map(match => match[1]?.trim())
        .filter((name): name is string => Boolean(name))
        .filter((name, index, list) => list.indexOf(name) === index);

    return names.map(name => ({
        name,
        type: 'STRING',
        required: true,
    }));
};

export const getPromptVariables = (prompt: UserPrompt): PromptVariable[] => {
    if (prompt.variables && prompt.variables.length > 0) {
        return prompt.variables;
    }
    return variablesFromContent(prompt.content);
};

export const hashRenderedContent = (content: string): string => {
    let hash = 2166136261;
    for (let i = 0; i < content.length; i += 1) {
        hash ^= content.charCodeAt(i);
        hash = Math.imul(hash, 16777619);
    }
    return (hash >>> 0).toString(16).padStart(8, '0');
};
