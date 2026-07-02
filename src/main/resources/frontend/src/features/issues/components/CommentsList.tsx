import React, { useCallback, useEffect, useState } from 'react';
import { AlertCircle, MessageSquare, Send, User } from 'lucide-react';
import toast from 'react-hot-toast';
import { getIssueComments, createIssueComment } from '../api/issuesApi';
import { IssueCommentDto } from '../types';
import { issueErrorMessage } from '../issueErrorMessage';
import { formatRelativeTime } from '../utils/formatters';
import styles from './CommentsList.module.css';

interface CommentsListProps {
    issueId: string;
}

const getCommentAuthor = (comment: IssueCommentDto): string => {
    return comment.createdBy || comment.authorId || 'Неизвестный автор';
};

const getCommentDate = (comment: IssueCommentDto): string => {
    return comment.createdAt || comment.updatedAt || new Date().toISOString();
};

export const CommentsList: React.FC<CommentsListProps> = ({ issueId }) => {
    const [comments, setComments] = useState<IssueCommentDto[]>([]);
    const [newComment, setNewComment] = useState('');
    const [isLoading, setIsLoading] = useState(false);
    const [isSaving, setIsSaving] = useState(false);
    const [error, setError] = useState<string | null>(null);

    const loadComments = useCallback(async () => {
        setIsLoading(true);
        setError(null);
        try {
            const data = await getIssueComments(issueId);
            setComments(data);
        } catch {
            setComments([]);
            setError('Комментарии временно недоступны');
        } finally {
            setIsLoading(false);
        }
    }, [issueId]);

    useEffect(() => {
        loadComments();
    }, [loadComments]);

    const handleAddComment = async () => {
        const text = newComment.trim();
        if (!text) return;

        setIsSaving(true);
        try {
            const comment = await createIssueComment(issueId, text);
            setComments(prev => [comment, ...prev]);
            setNewComment('');
            setError(null);
            toast.success('Комментарий добавлен');
        } catch (err) {
            toast.error(issueErrorMessage(err, 'Не удалось добавить комментарий'));
        } finally {
            setIsSaving(false);
        }
    };

    const handleKeyDown = (e: React.KeyboardEvent) => {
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

            <div className={styles.addForm}>
                <textarea
                    className={styles.textarea}
                    value={newComment}
                    onChange={e => setNewComment(e.target.value)}
                    onKeyDown={handleKeyDown}
                    placeholder="Напишите комментарий..."
                    rows={3}
                    disabled={isSaving}
                />
                <button
                    className={styles.sendButton}
                    onClick={handleAddComment}
                    disabled={!newComment.trim() || isSaving}
                >
                    <Send size={16} />
                    <span>{isSaving ? 'Отправка...' : 'Отправить'}</span>
                </button>
            </div>

            {error && (
                <div className={styles.errorState}>
                    <AlertCircle size={18} />
                    <span>{error}</span>
                </div>
            )}

            <div className={styles.list}>
                {isLoading ? (
                    <div className={styles.loading}>Загрузка комментариев...</div>
                ) : comments.length === 0 && !error ? (
                    <div className={styles.emptyState}>
                        <MessageSquare size={32} />
                        <p>Комментариев пока нет</p>
                    </div>
                ) : (
                    comments.map(comment => (
                        <div key={comment.id} className={styles.comment}>
                            <div className={styles.author}>
                                <div className={styles.avatar}>
                                    <User size={16} />
                                </div>
                                <div className={styles.authorInfo}>
                                    <span className={styles.authorName}>{getCommentAuthor(comment)}</span>
                                    <span className={styles.date}>{formatRelativeTime(getCommentDate(comment))}</span>
                                </div>
                            </div>
                            <div className={styles.commentText}>
                                {comment.content}
                            </div>
                        </div>
                    ))
                )}
            </div>
        </div>
    );
};
