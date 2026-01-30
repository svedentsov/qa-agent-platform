import { useMemo } from 'react';
import { Message } from '../types';

interface UseVisibleMessagesReturn {
  visibleMessages: Message[];
  messageBranchInfo: Map<string, { total: number; current: number; siblings: Message[] }>;
}

export const useVisibleMessages = (messages: Message[], activeBranches: Record<string, string> = {}): UseVisibleMessagesReturn => {
  return useMemo(() => {
    if (!messages.length) {
      return { visibleMessages: [], messageBranchInfo: new Map() };
    }
    const childrenMap = new Map<string, Message[]>();
    messages.forEach(m => {
      if (m.parentId) {
        if (!childrenMap.has(m.parentId)) {
          childrenMap.set(m.parentId, []);
        }
        childrenMap.get(m.parentId)!.push(m);
      }
    });
    childrenMap.forEach(children => children.sort((a, b) => new Date(a.createdAt).getTime() - new Date(b.createdAt).getTime()));

    const hiddenIds = new Set<string>();
    childrenMap.forEach((children, parentId) => {
      if (children.length > 1) {
        let selectedId = activeBranches[parentId];
        if (!selectedId || !children.some(c => c.id === selectedId)) {
          selectedId = children[children.length - 1].id;
        }
        children.forEach(child => {
          if (child.id !== selectedId) {
            hiddenIds.add(child.id);
          }
        });
      }
    });

    const branchInfo = new Map<string, { total: number; current: number; siblings: Message[] }>();
    messages.forEach(msg => {
      if (msg.type === 'assistant' && msg.parentId && !hiddenIds.has(msg.id)) {
        const siblings = childrenMap.get(msg.parentId) || [];
        if (siblings.length > 1) {
          const currentIndex = siblings.findIndex(s => s.id === msg.id);
          branchInfo.set(msg.id, { total: siblings.length, current: currentIndex + 1, siblings });
        }
      }
    });

    const visible = messages.filter(m => !hiddenIds.has(m.id));
    return { visibleMessages: visible, messageBranchInfo: branchInfo };
  }, [messages, activeBranches]);
};
