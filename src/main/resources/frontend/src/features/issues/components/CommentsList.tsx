import React, { useState, useEffect } from 'react';
import { useIssuesStore } from '../store/useIssuesStore';
import { IssueComment } from '../types';
import { formatRelativeTime } from '../utils/formatters';
import { User, MessageSquare, Send, Edit2, Trash2 } from 'lucide-react';
import toast from 'react-hot-toast';
import styles from './CommentsList.module.css';

interface CommentsListProps {
    issueId: string;
}

/**
 * Список комментариев к задаче с формой добавления
 */
export const CommentsList: React.FC<CommentsListProps> = ({ issueId }) => {
    const [comments, setComments] = useState<IssueComment[]>([]);
    const [newComment, setNewComment] = useState('');
    const [isLoading, setIsLoading] = useState(false);
    const [isSaving, setIsSaving] = useState(false);

    useEffect(() => {
        loadComments();
    }, [issueId]);

    const loadComments = async () => {
        setIsLoading(true);
        try {
            // TODO: Вызвать API метод получения комментариев
            await new Promise(resolve => setTimeout(resolve, 500));
            setComments([
                {
                    id: '1',
                    issueId,
                    author: { id: '1', displayName: 'Иван Петров', avatarUrl: '' },
                    text: 'Задача передана на проверку. Нужно проверить логику расчета.',
                    createdAt: new Date().toISOString(),
                    updatedAt: new Date().toISOString()
                },
                {
                    id: '2',
                    issueId,
                    author: { id: '2', displayName: 'Анна Сидорова', avatarUrl: '' },
                    text: 'Проверила, все работает корректно. Можно мерджить.',
                    createdAt: new Date(Date.now() - 3600000).toISOString(),
                    updatedAt: new Date(Date.now() - 3600000).toISOString()
                }
            ]);
        } catch (err) {
            toast.error('Ошибка при загрузке комментариев');
        } finally {
            setIsLoading(false);
        }
    };

    const handleAddComment = async () => {
        if (!newComment.trim()) return;

        setIsSaving(true);
        try {
            // TODO: Вызвать API метод добавления комментария
            await new Promise(resolve => setTimeout(resolve, 400));
            
            const comment: IssueComment = {
                id: String(Date.now()),
                issueId,
                author: { id: 'current', displayName: 'Текущий пользователь', avatarUrl: '' },
                text: newComment.trim(),
                createdAt: new Date().toISOString(),
                updatedAt: new Date().toISOString()
            };

            setComments(prev => [comment, ...prev]);
            setNewComment('');
            toast.success('Комментарий добавлен');
        } catch (err) {
            toast.error('Ошибка при добавлении комментария');
        } finally {
            setIsSaving(false);
        }
    };

    const handleKeyPress = (e: React.KeyboardEvent) => {
        if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault();
            handleAddComment();
        }
    };

    return (
        <div className={styles.container}>
            <div className={styles.header}>
                <MessageSquare size={18} />
                <h3 className={styles.title}>Комментарии ({comments.length})</h3>
            </div>

            {/* Форма добавления */}
            <div className={styles.addForm}>
                <textarea
                    className={styles.textarea}
                    value={newComment}
                    onChange={e => setNewComment(e.target.value)}
                    onKeyDown={handleKeyPress}
                    placeholder="Напишите комментарий..."
                    rows={2}
                    disabled={isSaving}
                />
                <button
                    className={styles.sendButton}
                    onClick={handleAddComment}
                    disabled={!newComment.trim() || isSaving}
                >
                    <Send size={16} />
                    <span>Отправить</span>
                </button>
            </div>

            {/* Список комментариев */}
            <div className={styles.list}>
                {isLoading ? (
                    <div className={styles.loading}>Загрузка комментариев...</div>
                ) : comments.length === 0 ? (
                    <div className={styles.emptyState}>
                        <MessageSquare size={32} />
                        <p>Пока нет комментариев</p>
                        <p className={styles.hint}>Будьте первым, кто оставит комментарий</p>
                    </div>
                ) : (
                    comments.map(comment => (
                        <div key={comment.id} className={styles.comment}>
                            <div className={styles.author}>
                                <div className={styles.avatar}>
                                    <User size={16} />
                                </div>
                                <div className={styles.authorInfo}>
                                    <span className={styles.authorName}>{comment.author.displayName}</span>
                                    <span className={styles.date}>{formatRelativeTime(comment.createdAt)}</span>
                                </div>
                                <div className={styles.commentActions}>
                                    <button className={styles.actionButton} title="Редактировать">
                                        <Edit2 size={14} />
                                    </button>
                                    <button className={styles.actionButton} title="Удалить">
                                        <Trash2 size={14} />
                                    </button>
                                </div>
                            </div>
                            <div className={styles.commentText}>
                                {comment.text}
                            </div>
                        </div>
                    ))
                )}
            </div>
        </div>
    );
};
