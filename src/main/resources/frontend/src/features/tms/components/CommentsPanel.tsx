import React, { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { MessageCircle, Plus, Loader2, Trash2, Edit2, Check, X, Smile, Reply, MoreHorizontal } from 'lucide-react';
import * as api from '../api/testCommentApi';
import {
  TestCaseComment,
  CommentType,
  CommentTypeType
} from '../types';
import { Heading } from '../../../components/elements';
import { confirmAction } from '@/components/confirmation/confirmAction';
import styles from './CommentsPanel.module.css';

interface CommentsPanelProps {
  testCaseId: string;
}

export const CommentsPanel: React.FC<CommentsPanelProps> = ({ testCaseId }) => {
  const queryClient = useQueryClient();
  const [newComment, setNewComment] = useState('');
  const [newCommentType, setNewCommentType] = useState<CommentTypeType>('COMMENT');
  const [replyingTo, setReplyingTo] = useState<TestCaseComment | null>(null);
  const [replyContent, setReplyContent] = useState('');
  const [editingComment, setEditingComment] = useState<TestCaseComment | null>(null);
  const [editContent, setEditContent] = useState('');
  const [showReplies, setShowReplies] = useState<Record<string, boolean>>({});

  // Fetch comments
  const { data: comments = [], isLoading } = useQuery({
    queryKey: ['testCaseComments', testCaseId],
    queryFn: () => api.getCommentsByTestCase(testCaseId),
    enabled: !!testCaseId,
  });

  // Fetch open questions count
  const { data: openQuestionsCount = 0 } = useQuery({
    queryKey: ['openQuestionsCount', testCaseId],
    queryFn: () => api.getOpenQuestionsCount(testCaseId),
    enabled: !!testCaseId,
  });

  // Create comment mutation
  const createMutation = useMutation({
    mutationFn: (comment: api.CreateCommentRequest) => api.createComment(testCaseId, comment),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testCaseComments', testCaseId] });
      setNewComment('');
      setReplyingTo(null);
      setReplyContent('');
    },
  });

  // Update comment mutation
  const updateMutation = useMutation({
    mutationFn: ({ id, content }: { id: string; content: string }) => api.updateComment(id, { content }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testCaseComments', testCaseId] });
      setEditingComment(null);
      setEditContent('');
    },
  });

  // Delete comment mutation
  const deleteMutation = useMutation({
    mutationFn: (id: string) => api.deleteComment(id),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testCaseComments', testCaseId] });
    },
  });

  // Resolve comment mutation
  const resolveMutation = useMutation({
    mutationFn: (id: string) => api.resolveComment(id),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testCaseComments', testCaseId] });
      queryClient.invalidateQueries({ queryKey: ['openQuestionsCount', testCaseId] });
    },
  });

  // Add reaction mutation
  const addReactionMutation = useMutation({
    mutationFn: ({ commentId, reaction }: { commentId: string; reaction: string }) =>
      api.addReaction(commentId, reaction),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testCaseComments', testCaseId] });
    },
  });

  // Remove reaction mutation
  const removeReactionMutation = useMutation({
    mutationFn: ({ commentId, reaction }: { commentId: string; reaction: string }) =>
      api.removeReaction(commentId, reaction),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['testCaseComments', testCaseId] });
    },
  });

  // Get replies for a comment
  const { data: replies = [], refetch: refetchReplies } = useQuery({
    queryKey: ['commentReplies', editingComment?.id || replyingTo?.id],
    queryFn: () => api.getReplies(editingComment?.id || replyingTo?.id || ''),
    enabled: !!(editingComment?.id || replyingTo?.id) && showReplies[editingComment?.id || replyingTo?.id || ''],
  });

  const handleSubmitComment = (e: React.FormEvent) => {
    e.preventDefault();
    if (!newComment.trim()) return;

    createMutation.mutate({
      content: newComment,
      type: newCommentType,
    });
  };

  const handleSubmitReply = (parentId: string) => {
    if (!replyContent.trim()) return;

    createMutation.mutate({
      content: replyContent,
      parentCommentId: parentId,
      type: 'COMMENT',
    });
  };

  const handleEditSubmit = (commentId: string) => {
    if (!editContent.trim()) return;
    updateMutation.mutate({ id: commentId, content: editContent });
  };

  const formatDate = (dateStr: string) => {
    return new Date(dateStr).toLocaleDateString('ru-RU', {
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    });
  };

  // Root comments (no parent)
  const rootComments = comments.filter((c) => !c.parentCommentId);

  // Reactions available
  const availableReactions = ['👍', '👎', '✅', '❌', '❓', '💡', '🎉', '🔥'];

  // Check if user has reacted
  const hasUserReacted = (comment: TestCaseComment, reaction: string) => {
    return comment.reactions?.[reaction]?.includes('currentUser') || false;
  };

  // Toggle reaction
  const toggleReaction = (commentId: string, reaction: string, hasReacted: boolean) => {
    if (hasReacted) {
      removeReactionMutation.mutate({ commentId, reaction });
    } else {
      addReactionMutation.mutate({ commentId, reaction });
    }
  };

  if (isLoading) {
    return (
      <div className={styles.loading}>
        <Loader2 className={styles.spinner} size={24} />
        <span>Загрузка комментариев...</span>
      </div>
    );
  }

  return (
    <div className={styles.container}>
      {/* Header */}
      <div className={styles.header}>
        <div className={styles.headerLeft}>
          <MessageCircle size={20} />
          <Heading level={3} className={styles.title}>Комментарии</Heading>
          <span className={styles.count}>{comments.length}</span>
          {openQuestionsCount > 0 && (
            <span className={styles.openQuestions}>{openQuestionsCount} открытых вопросов</span>
          )}
        </div>
      </div>

      {/* New Comment Form */}
      <form className={styles.newCommentForm} onSubmit={handleSubmitComment}>
        <div className={styles.commentTypeSelector}>
          <button
            type="button"
            className={`${styles.typeButton} ${newCommentType === 'COMMENT' ? styles.active : ''}`}
            onClick={() => setNewCommentType('COMMENT')}
          >
            Комментарий
          </button>
          <button
            type="button"
            className={`${styles.typeButton} ${newCommentType === 'QUESTION' ? styles.active : ''}`}
            onClick={() => setNewCommentType('QUESTION')}
          >
            Вопрос
          </button>
        </div>
        <textarea
          className={styles.commentInput}
          value={newComment}
          onChange={(e) => setNewComment(e.target.value)}
          placeholder={newCommentType === 'QUESTION' ? 'Задайте вопрос...' : 'Напишите комментарий...'}
          rows={3}
        />
        <div className={styles.formActions}>
          <button
            type="submit"
            className={styles.submitButton}
            disabled={!newComment.trim() || createMutation.isPending}
          >
            <Plus size={16} />
            {createMutation.isPending ? 'Отправка...' : 'Отправить'}
          </button>
        </div>
      </form>

      {/* Comments List */}
      <div className={styles.commentsList}>
        {rootComments.length === 0 ? (
          <div className={styles.emptyState}>
            <MessageCircle size={32} className={styles.emptyIcon} />
            <p>Нет комментариев</p>
            <p className={styles.emptyHint}>Будьте первым, кто оставит комментарий</p>
          </div>
        ) : (
          rootComments.map((comment) => (
            <CommentItem
              key={comment.id}
              comment={comment}
              allComments={comments}
              onReply={(c) => {
                setReplyingTo(c);
                setReplyContent('');
              }}
              onEdit={(c) => {
                setEditingComment(c);
                setEditContent(c.content);
              }}
              onDelete={async (id) => {
                if (await confirmAction('Удалить комментарий?')) {
                  deleteMutation.mutate(id);
                }
              }}
              onResolve={(id) => resolveMutation.mutate(id)}
              onToggleReplies={(id) => {
                setShowReplies((prev) => ({ ...prev, [id]: !prev[id] }));
              }}
              showReplies={showReplies[comment.id]}
              replyingTo={replyingTo}
              replyContent={replyContent}
              onReplyContentChange={setReplyContent}
              onSubmitReply={handleSubmitReply}
              onCancelReply={() => setReplyingTo(null)}
              editingComment={editingComment}
              editContent={editContent}
              onEditContentChange={setEditContent}
              onSubmitEdit={handleEditSubmit}
              onCancelEdit={() => setEditingComment(null)}
              onToggleReaction={toggleReaction}
              hasUserReacted={hasUserReacted}
              availableReactions={availableReactions}
              formatDate={formatDate}
              isSubmitting={createMutation.isPending || updateMutation.isPending}
            />
          ))
        )}
      </div>
    </div>
  );
};

// Comment Item Component
interface CommentItemProps {
  comment: TestCaseComment;
  allComments: TestCaseComment[];
  onReply: (comment: TestCaseComment) => void;
  onEdit: (comment: TestCaseComment) => void;
  onDelete: (id: string) => void;
  onResolve: (id: string) => void;
  onToggleReplies: (id: string) => void;
  showReplies: boolean;
  replyingTo: TestCaseComment | null;
  replyContent: string;
  onReplyContentChange: (content: string) => void;
  onSubmitReply: (parentId: string) => void;
  onCancelReply: () => void;
  editingComment: TestCaseComment | null;
  editContent: string;
  onEditContentChange: (content: string) => void;
  onSubmitEdit: (commentId: string) => void;
  onCancelEdit: () => void;
  onToggleReaction: (commentId: string, reaction: string, hasReacted: boolean) => void;
  hasUserReacted: (comment: TestCaseComment, reaction: string) => boolean;
  availableReactions: string[];
  formatDate: (dateStr: string) => string;
  isSubmitting: boolean;
  depth?: number;
}

const CommentItem: React.FC<CommentItemProps> = ({
  comment,
  allComments,
  onReply,
  onEdit,
  onDelete,
  onResolve,
  onToggleReplies,
  showReplies,
  replyingTo,
  replyContent,
  onReplyContentChange,
  onSubmitReply,
  onCancelReply,
  editingComment,
  editContent,
  onEditContentChange,
  onSubmitEdit,
  onCancelEdit,
  onToggleReaction,
  hasUserReacted,
  availableReactions,
  formatDate,
  isSubmitting,
  depth = 0,
}) => {
  const replies = allComments.filter((c) => c.parentCommentId === comment.id);
  const isEditing = editingComment?.id === comment.id;
  const isReplying = replyingTo?.id === comment.id;

  return (
    <div className={`${styles.commentItem} ${depth > 0 ? styles.nested : ''}`}>
      {/* Comment Header */}
      <div className={styles.commentHeader}>
        <div className={styles.authorInfo}>
          <span className={styles.author}>{comment.createdBy}</span>
          <span className={styles.date}>{formatDate(comment.createdAt)}</span>
          {comment.commentType === 'QUESTION' && (
            <span className={styles.questionBadge}>Вопрос</span>
          )}
          {comment.commentType === 'REVIEW' && (
            <span className={styles.reviewBadge}>Ревью</span>
          )}
          {comment.isResolved && (
            <span className={styles.resolvedBadge}>Решён</span>
          )}
        </div>
        <div className={styles.commentActions}>
          <button
            className={styles.actionButton}
            onClick={() => onReply(comment)}
            title="Ответить"
          >
            <Reply size={14} />
          </button>
          <button
            className={styles.actionButton}
            onClick={() => onEdit(comment)}
            title="Редактировать"
          >
            <Edit2 size={14} />
          </button>
          {comment.commentType === 'QUESTION' && !comment.isResolved && (
            <button
              className={`${styles.actionButton} ${styles.resolveButton}`}
              onClick={() => onResolve(comment.id)}
              title="Отметить как решённый"
            >
              <Check size={14} />
            </button>
          )}
          <button
            className={`${styles.actionButton} ${styles.danger}`}
            onClick={() => onDelete(comment.id)}
            title="Удалить"
          >
            <Trash2 size={14} />
          </button>
        </div>
      </div>

      {/* Comment Content */}
      {isEditing ? (
        <div className={styles.editForm}>
          <textarea
            className={styles.editInput}
            value={editContent}
            onChange={(e) => onEditContentChange(e.target.value)}
            rows={3}
          />
          <div className={styles.editActions}>
            <button
              className={styles.saveButton}
              onClick={() => onSubmitEdit(comment.id)}
              disabled={!editContent.trim() || isSubmitting}
            >
              <Check size={14} />
              Сохранить
            </button>
            <button className={styles.cancelButton} onClick={onCancelEdit}>
              <X size={14} />
              Отмена
            </button>
          </div>
        </div>
      ) : (
        <div className={styles.commentContent}>{comment.content}</div>
      )}

      {/* Reactions */}
      <div className={styles.reactionsSection}>
        {availableReactions.map((reaction) => {
          const hasReacted = hasUserReacted(comment, reaction);
          const count = comment.reactions?.[reaction]?.length || 0;
          return (
            <button
              key={reaction}
              className={`${styles.reactionButton} ${hasReacted ? styles.reacted : ''}`}
              onClick={() => onToggleReaction(comment.id, reaction, hasReacted)}
            >
              {reaction} {count > 0 && <span className={styles.reactionCount}>{count}</span>}
            </button>
          );
        })}
      </div>

      {/* Reply Form */}
      {isReplying && (
        <div className={styles.replyForm}>
          <textarea
            className={styles.replyInput}
            value={replyContent}
            onChange={(e) => onReplyContentChange(e.target.value)}
            placeholder="Напишите ответ..."
            rows={2}
          />
          <div className={styles.replyActions}>
            <button
              className={styles.submitReplyButton}
              onClick={() => onSubmitReply(comment.id)}
              disabled={!replyContent.trim() || isSubmitting}
            >
              <Reply size={14} />
              Ответить
            </button>
            <button className={styles.cancelReplyButton} onClick={onCancelReply}>
              Отмена
            </button>
          </div>
        </div>
      )}

      {/* Replies */}
      {replies.length > 0 && (
        <div className={styles.repliesSection}>
          <button
            className={styles.toggleRepliesButton}
            onClick={() => onToggleReplies(comment.id)}
          >
            {showReplies ? 'Скрыть' : `Показать ${replies.length} ответов`}
          </button>
          {showReplies && (
            <div className={styles.repliesList}>
              {replies.map((reply) => (
                <CommentItem
                  key={reply.id}
                  comment={reply}
                  allComments={allComments}
                  onReply={onReply}
                  onEdit={onEdit}
                  onDelete={onDelete}
                  onResolve={onResolve}
                  onToggleReplies={onToggleReplies}
                  showReplies={showReplies}
                  replyingTo={replyingTo}
                  replyContent={replyContent}
                  onReplyContentChange={onReplyContentChange}
                  onSubmitReply={onSubmitReply}
                  onCancelReply={onCancelReply}
                  editingComment={editingComment}
                  editContent={editContent}
                  onEditContentChange={onEditContentChange}
                  onSubmitEdit={onSubmitEdit}
                  onCancelEdit={onCancelEdit}
                  onToggleReaction={onToggleReaction}
                  hasUserReacted={hasUserReacted}
                  availableReactions={availableReactions}
                  formatDate={formatDate}
                  isSubmitting={isSubmitting}
                  depth={depth + 1}
                />
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  );
};

export default CommentsPanel;
