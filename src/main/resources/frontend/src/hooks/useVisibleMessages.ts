import { useMemo } from 'react';
import { Message } from '../types';

/**
 * @interface UseVisibleMessagesReturn
 * @description Определяет возвращаемое значение хука `useVisibleMessages`.
 */
interface UseVisibleMessagesReturn {
  /** @property {Message[]} visibleMessages - Отфильтрованный массив сообщений, которые должны быть видимы в UI. */
  visibleMessages: Message[];
  /** @property {Map<string, { total: number; current: number; siblings: Message[] }>} messageBranchInfo - Map с информацией о ветвлении для каждого сообщения ассистента. */
  messageBranchInfo: Map<string, { total: number; current: number; siblings: Message[] }>;
}

/**
 * @description "Чистый" хук-селектор для инкапсуляции сложной логики определения видимых сообщений
 * с учетом ветвления ответов ассистента. Он зависит только от переданных ему данных.
 *
 * @param {Message[]} messages - Полный массив всех сообщений в сессии.
 * @param {Record<string, string>} [activeBranches={}] - Карта активных веток для данной сессии, полученная из кэша React Query.
 * @returns {UseVisibleMessagesReturn} Объект с отфильтрованными сообщениями и информацией о ветках.
 */
export const useVisibleMessages = (messages: Message[], activeBranches: Record<string, string> = {}): UseVisibleMessagesReturn => {
  return useMemo(() => {
    if (!messages.length) {
      return { visibleMessages: [], messageBranchInfo: new Map() };
    }
    // 1. Группируем все сообщения по их родителям.
    const childrenMap = new Map<string, Message[]>();
    messages.forEach(m => {
      if (m.parentId) {
        if (!childrenMap.has(m.parentId)) {
          childrenMap.set(m.parentId, []);
        }
        childrenMap.get(m.parentId)!.push(m);
      }
    });
    // Сортируем дочерние сообщения по дате создания для консистентности.
    childrenMap.forEach(children => children.sort((a, b) => new Date(a.createdAt).getTime() - new Date(b.createdAt).getTime()));

    // 2. Определяем, какие сообщения нужно скрыть.
    const hiddenIds = new Set<string>();
    childrenMap.forEach((children, parentId) => {
      if (children.length > 1) {
        let selectedId = activeBranches[parentId];
        // Если активная ветка не выбрана или не существует, выбираем последнюю.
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

    // 3. Собираем мета-информацию о ветках для видимых сообщений.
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
