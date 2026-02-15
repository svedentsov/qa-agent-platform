import { useState, useCallback } from 'react';

/**
 * Хук для управления списком тегов с возможностью добавления и удаления
 * @param initialTags - начальный список тегов
 * @returns объект с состоянием тегов и функциями управления
 */
export const useTags = (initialTags: string[] = []) => {
  const [tags, setTags] = useState<string[]>(initialTags);

  /**
   * Добавить тег, если его ещё нет в списке
   * @param tag - тег для добавления
   * @returns true если тег был добавлен, false если уже существовал
   */
  const addTag = useCallback((tag: string): boolean => {
    const normalizedTag = tag.trim().toLowerCase();
    if (!normalizedTag) return false;

    setTags(prev => {
      if (prev.some(t => t.toLowerCase() === normalizedTag)) {
        return prev;
      }
      return [...prev, tag.trim()];
    });
    return true;
  }, []);

  /**
   * Удалить тег по индексу
   */
  const removeTag = useCallback((index: number) => {
    setTags(prev => prev.filter((_, i) => i !== index));
  }, []);

  /**
   * Удалить тег по значению
   */
  const removeTagByValue = useCallback((tag: string) => {
    const normalizedTag = tag.trim().toLowerCase();
    setTags(prev => prev.filter(t => t.toLowerCase() !== normalizedTag));
  }, []);

  /**
   * Проверить наличие тега
   */
  const hasTag = useCallback((tag: string): boolean => {
    const normalizedTag = tag.trim().toLowerCase();
    return tags.some(t => t.toLowerCase() === normalizedTag);
  }, [tags]);

  /**
   * Переключить наличие тега
   */
  const toggleTag = useCallback((tag: string) => {
    const normalizedTag = tag.trim().toLowerCase();
    if (hasTag(normalizedTag)) {
      removeTagByValue(tag);
    } else {
      addTag(tag);
    }
  }, [hasTag, removeTagByValue, addTag]);

  /**
   * Заменить все теги
   */
  const setAllTags = useCallback((newTags: string[]) => {
    setTags(newTags);
  }, []);

  /**
   * Сбросить теги к начальному состоянию
   */
  const resetTags = useCallback(() => {
    setTags(initialTags);
  }, [initialTags]);

  /**
   * Очистить все теги
   */
  const clearTags = useCallback(() => {
    setTags([]);
  }, []);

  return {
    tags,
    setTags: setAllTags,
    addTag,
    removeTag,
    removeTagByValue,
    hasTag,
    toggleTag,
    resetTags,
    clearTags,
    count: tags.length,
  };
};

export default useTags;
