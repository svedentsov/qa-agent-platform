import { useState, useCallback } from 'react';
import { Message, SourceCitation } from '../../../types';

interface MessageActionsConfig {
    onStartEdit: () => void;
    onCancelEdit: () => void;
    onRegenerate: () => void;
    onUpdateContent: (id: string, content: string) => void;
    onDelete: () => void;
    onStop: () => void;
    onSelectBranch: (childId: string) => void;
    onSendFeedback: (isHelpful: boolean) => void;
}

export const useMessageActions = (message: Message, config: MessageActionsConfig) => {
    const [viewingSource, setViewingSource] = useState<SourceCitation | null>(null);

    const handleBranchSelection = useCallback((childId: string) => {
        if (message.parentId) {
            config.onSelectBranch(childId);
        }
    }, [message.parentId, config]);

    const handleFeedback = useCallback((isHelpful: boolean) => {
        if (message.requestId) {
            config.onSendFeedback(isHelpful);
        }
    }, [message.requestId, config]);

    const handleSaveContent = useCallback((newContent: string) => {
        config.onUpdateContent(message.id, newContent);
    }, [message.id, config]);

    return {
        viewingSource,
        setViewingSource,
        handleBranchSelection,
        handleFeedback,
        handleSaveContent,
        handleRegenerate: config.onRegenerate,
        handleDelete: config.onDelete,
        handleStop: config.onStop,
        handleStartEdit: config.onStartEdit,
        handleCancelEdit: config.onCancelEdit
    };
};
