import type { AgentDefinition } from './types';

export interface CustomAgentRecord {
  id: string;
  name: string;
  description: string;
  prompt: string;
  modelName?: string;
  skillIds: string[];
  createdAt: string;
  updatedAt: string;
}

export type CustomAgentDefinition = AgentDefinition & {
  isCustomAgent: true;
  customAgentId: string;
  prompt: string;
  modelName?: string;
  skillIds?: string[];
};

export type CustomAgentInput = {
  id?: string;
  name: string;
  description: string;
  prompt: string;
  modelName?: string;
  skillIds?: string[];
};

export const CUSTOM_AGENTS_STORAGE_KEY = 'agents.customAgents.v1';
export const CUSTOM_AGENTS_CHANGED_EVENT = 'agents.customAgents.changed';

const normalizeText = (value: unknown) => (typeof value === 'string' ? value : '');
const normalizeModelName = (value: unknown) => {
  const modelName = normalizeText(value).trim();
  return modelName.length > 0 ? modelName : undefined;
};

const normalizeSkillIds = (value: unknown): string[] => {
  if (!Array.isArray(value)) {
    return [];
  }
  return value
    .filter((item): item is string => typeof item === 'string' && item.trim().length > 0)
    .map((item) => item.trim())
    .filter((item, index, items) => items.indexOf(item) === index);
};

const createId = () => {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `custom-agent-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
};

const normalizeRecord = (value: Partial<CustomAgentRecord> | null | undefined): CustomAgentRecord | null => {
  if (!value || typeof value.id !== 'string' || value.id.trim().length === 0) {
    return null;
  }

  const now = new Date().toISOString();
  return {
    id: value.id,
    name: normalizeText(value.name).trim() || 'Без названия',
    description: normalizeText(value.description).trim(),
    prompt: normalizeText(value.prompt),
    modelName: normalizeModelName(value.modelName),
    skillIds: normalizeSkillIds(value.skillIds),
    createdAt: normalizeText(value.createdAt) || now,
    updatedAt: normalizeText(value.updatedAt) || now,
  };
};

const emitChanged = () => {
  if (typeof window === 'undefined') {
    return;
  }
  window.dispatchEvent(new Event(CUSTOM_AGENTS_CHANGED_EVENT));
};

export const readCustomAgents = (): CustomAgentRecord[] => {
  if (typeof window === 'undefined') {
    return [];
  }

  try {
    const parsed = JSON.parse(window.localStorage.getItem(CUSTOM_AGENTS_STORAGE_KEY) || '[]');
    if (!Array.isArray(parsed)) {
      return [];
    }
    return parsed
      .map((item) => normalizeRecord(item))
      .filter((item): item is CustomAgentRecord => Boolean(item))
      .sort((left, right) => right.updatedAt.localeCompare(left.updatedAt));
  } catch {
    return [];
  }
};

const writeCustomAgents = (agents: CustomAgentRecord[]) => {
  if (typeof window === 'undefined') {
    return;
  }
  window.localStorage.setItem(CUSTOM_AGENTS_STORAGE_KEY, JSON.stringify(agents));
  emitChanged();
};

export const findCustomAgent = (id: string | null | undefined) => {
  if (!id) {
    return null;
  }
  return readCustomAgents().find((agent) => agent.id === id) ?? null;
};

export const saveCustomAgent = (input: CustomAgentInput): CustomAgentRecord => {
  const now = new Date().toISOString();
  const agents = readCustomAgents();
  const existing = input.id ? agents.find((agent) => agent.id === input.id) : null;
  const nextAgent: CustomAgentRecord = {
    id: existing?.id ?? input.id ?? createId(),
    name: input.name.trim() || 'Без названия',
    description: input.description.trim(),
    prompt: input.prompt,
    modelName: normalizeModelName(input.modelName),
    skillIds: normalizeSkillIds(input.skillIds),
    createdAt: existing?.createdAt ?? now,
    updatedAt: now,
  };

  const nextAgents = existing
    ? agents.map((agent) => (agent.id === existing.id ? nextAgent : agent))
    : [nextAgent, ...agents];

  writeCustomAgents(nextAgents);
  return nextAgent;
};

export const deleteCustomAgent = (id: string) => {
  const nextAgents = readCustomAgents().filter((agent) => agent.id !== id);
  writeCustomAgents(nextAgents);
};

export const customAgentToDefinition = (agent: CustomAgentRecord): CustomAgentDefinition => ({
  name: agent.name,
  description: agent.description,
  implementationClass: 'local.custom-agent',
  level: 'L3',
  tags: ['custom', 'builder'],
  promptTemplateName: agent.name,
  requiresApproval: false,
  createdAt: agent.createdAt,
  updatedAt: agent.updatedAt,
  isCustomAgent: true,
  customAgentId: agent.id,
  prompt: agent.prompt,
  modelName: agent.modelName,
  skillIds: agent.skillIds,
});

export const isCustomAgentDefinition = (agent: AgentDefinition | null | undefined): agent is CustomAgentDefinition =>
  Boolean(agent && (agent as Partial<CustomAgentDefinition>).isCustomAgent);
