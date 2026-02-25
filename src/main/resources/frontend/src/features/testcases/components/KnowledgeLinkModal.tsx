import React, { useState, useEffect } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { 
  Search, 
  Loader2, 
  Plus, 
  BookOpen, 
  Link2,
  Check
} from 'lucide-react';
import toast from 'react-hot-toast';
import * as knowledgeApi from '../../knowledge/api/knowledgeApi';
import * as traceabilityApi from '../api/traceabilityApi';
import { ModalOverlay, Button } from '../../../components';
import styles from './KnowledgeLinkModal.module.css';

interface KnowledgeLinkModalProps {
  isOpen: boolean;
  onClose: () => void;
  testCaseId: string;
  linkedPageIds: string[]; // Уже прикреплённые страницы
}

/**
 * Модальное окно для прикрепления страниц из Базы знаний к тест-кейсу
 */
export const KnowledgeLinkModal: React.FC<KnowledgeLinkModalProps> = ({
  isOpen,
  onClose,
  testCaseId,
  linkedPageIds = [],
}) => {
  const queryClient = useQueryClient();
  const [searchQuery, setSearchQuery] = useState('');
  const [selectedPages, setSelectedPages] = useState<Set<string>>(new Set());

  // Сброс состояния при открытии
  useEffect(() => {
    if (isOpen) {
      setSearchQuery('');
      setSelectedPages(new Set());
    }
  }, [isOpen]);

  // Загрузка страниц Базы знаний
  const { 
    data: knowledgePages = [], 
    isLoading, 
    error 
  } = useQuery({
    queryKey: ['knowledge-pages-for-linking'],
    queryFn: () => knowledgeApi.getKnowledgePages(),
    enabled: isOpen,
  });

  // Фильтрация страниц по поиску
  const filteredPages = knowledgePages.filter(page => 
    page.title.toLowerCase().includes(searchQuery.toLowerCase()) &&
    !linkedPageIds.includes(page.id!) // Исключаем уже прикреплённые
  );

  // Мутация для создания связи
  const linkMutation = useMutation({
    mutationFn: ({ pageId, linkType }: { pageId: string; linkType: traceabilityApi.LinkType }) => 
      traceabilityApi.linkTestCaseToKnowledgePage(
        testCaseId, 
        pageId, 
        linkType,
        'manual'
      ),
    onSuccess: () => {
      toast.success('Страница прикреплена');
      queryClient.invalidateQueries({ queryKey: ['traceability', 'test-case', testCaseId] });
    },
    onError: (error: Error) => {
      toast.error(`Ошибка прикрепления: ${error.message}`);
    }
  });

  // Обработчик переключения выбора страницы
  const handleTogglePage = (pageId: string) => {
    setSelectedPages(prev => {
      const newSet = new Set(prev);
      if (newSet.has(pageId)) {
        newSet.delete(pageId);
      } else {
        newSet.add(pageId);
      }
      return newSet;
    });
  };

  // Обработчик прикрепления выбранных страниц
  const handleLink = async () => {
    if (selectedPages.size === 0) return;

    // Прикрепляем все выбранные страницы
    const promises = Array.from(selectedPages).map(pageId => 
      linkMutation.mutateAsync({ pageId, linkType: 'DERIVED_FROM' })
    );

    try {
      await Promise.all(promises);
      toast.success(`Прикреплено ${selectedPages.size} страниц`);
      setSelectedPages(new Set());
      onClose();
    } catch (error) {
      // Ошибка уже обработана в onError мутации
    }
  };

  const handleClose = () => {
    if (linkMutation.isPending) return;
    setSelectedPages(new Set());
    onClose();
  };

  const isLoadingLink = linkMutation.isPending;
  const hasSelection = selectedPages.size > 0;

  return (
    <ModalOverlay
      isOpen={isOpen}
      onClose={handleClose}
      title="Прикрепить из Базы знаний"
    >
      <div className={styles.container}>
        {/* Поиск */}
        <div className={styles.searchWrapper}>
          <Search size={18} className={styles.searchIcon} />
          <input
            type="text"
            className={styles.searchInput}
            placeholder="Поиск по названию..."
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            disabled={isLoading}
          />
        </div>

        {/* Статус загрузки / ошибка */}
        {isLoading && (
          <div className={styles.loading}>
            <Loader2 className="spin" size={24} />
            <span>Загрузка страниц...</span>
          </div>
        )}

        {error && (
          <div className={styles.error}>
            <span>Ошибка загрузки страниц</span>
            <Button 
              variant="secondary" 
              size="small"
              onClick={() => queryClient.invalidateQueries({ queryKey: ['knowledge-pages-for-linking'] })}
            >
              Повторить
            </Button>
          </div>
        )}

        {/* Список страниц */}
        {!isLoading && !error && (
          <div className={styles.pagesList}>
            {filteredPages.length === 0 ? (
              <div className={styles.empty}>
                {searchQuery ? (
                  <>Нет страниц по запросу "{searchQuery}"</>
                ) : linkedPageIds.length === knowledgePages.length ? (
                  <>Все страницы уже прикреплены</>
                ) : (
                  <>В базе знаний нет страниц</>
                )}
              </div>
            ) : (
              filteredPages.map(page => {
                const isSelected = selectedPages.has(page.id!);
                return (
                  <div
                    key={page.id}
                    className={`${styles.pageItem} ${isSelected ? styles.selected : ''}`}
                    onClick={() => handleTogglePage(page.id!)}
                  >
                    <div className={styles.pageIcon}>
                      <BookOpen size={18} />
                    </div>
                    <div className={styles.pageContent}>
                      <div className={styles.pageTitle}>{page.title}</div>
                      <div className={styles.pageMeta}>
                        {page.status && (
                          <span className={`${styles.statusBadge} ${styles[page.status.toLowerCase()]}`}>
                            {page.status === 'SUCCESS' ? 'Готов' : 
                             page.status === 'INDEXING' ? 'Индексируется' :
                             page.status === 'FAILED' ? 'Ошибка' : 'Ожидает'}
                          </span>
                        )}
                        {page.id && (
                          <span className={styles.pageId}>ID: {page.id.slice(0, 8)}...</span>
                        )}
                      </div>
                    </div>
                    <div className={styles.pageCheck}>
                      {isSelected ? <Check size={18} /> : <Plus size={18} />}
                    </div>
                  </div>
                );
              })
            )}
          </div>
        )}

        {/* Подвал с информацией и кнопками */}
        <div className={styles.footer}>
          <div className={styles.footerInfo}>
            <Link2 size={14} />
            <span>
              {hasSelection 
                ? `Выбрано: ${selectedPages.size}` 
                : `${filteredPages.length} страниц доступно`}
            </span>
          </div>
          <div className={styles.footerActions}>
            <Button
              variant="secondary"
              onClick={handleClose}
              disabled={isLoadingLink}
            >
              Отмена
            </Button>
            <Button
              variant="primary"
              onClick={handleLink}
              disabled={!hasSelection || isLoadingLink}
              icon={isLoadingLink ? <Loader2 size={16} className="spin" /> : <Link2 size={16} />}
            >
              {isLoadingLink ? 'Прикрепление...' : `Прикрепить (${selectedPages.size})`}
            </Button>
          </div>
        </div>
      </div>
    </ModalOverlay>
  );
};

export default KnowledgeLinkModal;
