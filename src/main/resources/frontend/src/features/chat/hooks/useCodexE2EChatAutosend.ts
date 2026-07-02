import { useEffect, useRef } from 'react';
import type { ChatAgentMention, ChatInteractionMode, ChatSkillFileMention, ChatSkillMention } from '@/types';

const CODEX_E2E_CHAT_SEND_PARAM = 'codexE2eChatSend';

type ChatAutosend = (
  text: string,
  fileIds?: string[],
  knowledgePageIds?: string[],
  promptUsages?: undefined,
  modelName?: string,
  interactionMode?: ChatInteractionMode,
  agentMentions?: ChatAgentMention[],
) => void;

interface UseCodexE2EChatAutosendProps {
  isLoading: boolean;
  isStreaming: boolean;
  sendMessage: ChatAutosend;
}

const isLocalE2EHost = () => {
  if (typeof window === 'undefined') {
    return false;
  }

  return ['localhost', '127.0.0.1', '[::1]', '::1'].includes(window.location.hostname);
};

const stringIdsOrUndefined = (value: unknown): string[] | undefined => {
  if (!Array.isArray(value)) {
    return undefined;
  }

  return value.filter((item): item is string => typeof item === 'string' && item.trim().length > 0);
};

const stringOrUndefined = (value: unknown): string | undefined =>
  typeof value === 'string' && value.trim().length > 0 ? value : undefined;

const parseSkillFiles = (value: unknown): ChatSkillFileMention[] | undefined => {
  if (!Array.isArray(value)) {
    return undefined;
  }

  const files = value
    .slice(0, 20)
    .map((item): ChatSkillFileMention | null => {
      if (!item || typeof item !== 'object') {
        return null;
      }

      const record = item as Record<string, unknown>;
      const path = stringOrUndefined(record.path);
      if (!path) {
        return null;
      }

      return {
        path,
        mimeType: stringOrUndefined(record.mimeType),
        contentText: stringOrUndefined(record.contentText),
        sizeBytes: typeof record.sizeBytes === 'number' ? record.sizeBytes : undefined,
        sha256: stringOrUndefined(record.sha256),
      };
    })
    .filter((file): file is ChatSkillFileMention => file !== null);

  return files.length > 0 ? files : undefined;
};

const parseSkillMentions = (value: unknown): ChatSkillMention[] | undefined => {
  if (!Array.isArray(value)) {
    return undefined;
  }

  const skills = value
    .slice(0, 20)
    .map((item): ChatSkillMention | null => {
      if (!item || typeof item !== 'object') {
        return null;
      }

      const record = item as Record<string, unknown>;
      const name = stringOrUndefined(record.name);
      const id = stringOrUndefined(record.id);
      const skillMd = stringOrUndefined(record.skillMd);
      if (!skillMd || (!name && !id)) {
        return null;
      }

      return {
        id,
        name: name ?? id ?? 'runtime-skill',
        description: stringOrUndefined(record.description),
        skillMd,
        sourceUrl: stringOrUndefined(record.sourceUrl),
        version: stringOrUndefined(record.version),
        versionId: stringOrUndefined(record.versionId),
        contentHash: stringOrUndefined(record.contentHash),
        validationStatus: stringOrUndefined(record.validationStatus),
        sourceType: stringOrUndefined(record.sourceType),
        files: parseSkillFiles(record.files),
      };
    })
    .filter((skill): skill is ChatSkillMention => skill !== null);

  return skills.length > 0 ? skills : undefined;
};

const parseAgentMentions = (value: unknown): ChatAgentMention[] | undefined => {
  if (!Array.isArray(value)) {
    return undefined;
  }

  const mentions = value
    .slice(0, 5)
    .map((item): ChatAgentMention | null => {
      if (!item || typeof item !== 'object') {
        return null;
      }

      const record = item as Record<string, unknown>;
      const name = stringOrUndefined(record.name);
      const id = stringOrUndefined(record.id);
      if (!name && !id) {
        return null;
      }

      return {
        id,
        name: name ?? id ?? 'custom-agent',
        description: stringOrUndefined(record.description),
        prompt: stringOrUndefined(record.prompt),
        modelName: stringOrUndefined(record.modelName),
        skills: parseSkillMentions(record.skills),
        skillIds: stringIdsOrUndefined(record.skillIds) ?? [],
        custom: record.custom === false ? false : true,
      };
    })
    .filter((mention): mention is ChatAgentMention => mention !== null);

  return mentions.length > 0 ? mentions : undefined;
};

const parseCodexE2EChatPayload = (rawPayload: string) => {
  const parsed = JSON.parse(rawPayload) as Record<string, unknown>;
  const text = typeof parsed.text === 'string' ? parsed.text : '';
  const interactionMode: ChatInteractionMode = parsed.interactionMode === 'CHAT' ? 'CHAT' : 'AGENT';
  const modelName = typeof parsed.modelName === 'string' && parsed.modelName.trim().length > 0
    ? parsed.modelName
    : undefined;

  return {
    text,
    fileIds: stringIdsOrUndefined(parsed.fileIds),
    knowledgePageIds: stringIdsOrUndefined(parsed.knowledgePageIds),
    modelName,
    interactionMode,
    agentMentions: parseAgentMentions(parsed.agentMentions),
  };
};

export const useCodexE2EChatAutosend = ({
  isLoading,
  isStreaming,
  sendMessage,
}: UseCodexE2EChatAutosendProps) => {
  const processedE2EPayloadRef = useRef<string | null>(null);

  useEffect(() => {
    if (!isLocalE2EHost() || isLoading || isStreaming) {
      return;
    }

    const url = new URL(window.location.href);
    const rawPayload = url.searchParams.get(CODEX_E2E_CHAT_SEND_PARAM);
    if (!rawPayload || processedE2EPayloadRef.current === rawPayload) {
      return;
    }

    try {
      const payload = parseCodexE2EChatPayload(rawPayload);
      const hasText = payload.text.trim().length > 0;
      const hasFiles = (payload.fileIds?.length ?? 0) > 0;
      const hasKnowledge = (payload.knowledgePageIds?.length ?? 0) > 0;
      if (!hasText && !hasFiles && !hasKnowledge) {
        return;
      }

      processedE2EPayloadRef.current = rawPayload;
      url.searchParams.delete(CODEX_E2E_CHAT_SEND_PARAM);
      window.history.replaceState(null, '', `${url.pathname}${url.search}${url.hash}`);
      sendMessage(
        payload.text,
        payload.fileIds,
        payload.knowledgePageIds,
        undefined,
        payload.modelName,
        payload.interactionMode,
        payload.agentMentions,
      );
    } catch (error) {
      console.warn('Не удалось обработать payload Codex E2E для чата:', error);
    }
  }, [isLoading, isStreaming, sendMessage]);
};
