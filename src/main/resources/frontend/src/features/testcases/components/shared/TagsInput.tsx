import React, { useState } from 'react';
import { X } from 'lucide-react';
import sharedStyles from '../../pages/styles/shared.module.css';
import styles from './shared.module.css';

interface TagsInputProps {
  tags: string[];
  onAddTag: (tag: string) => boolean;
  onRemoveTag: (tag: string) => void;
  readOnly?: boolean;
  placeholder?: string;
  className?: string;
  id?: string;
}

export const TagsInput: React.FC<TagsInputProps> = ({
  tags,
  onAddTag,
  onRemoveTag,
  readOnly = false,
  placeholder = 'Введите тег и нажмите Enter',
  className,
  id,
}) => {
  const [newTag, setNewTag] = useState('');

  const handleKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === 'Enter' && newTag.trim()) {
      e.preventDefault();
      if (onAddTag(newTag.trim())) {
        setNewTag('');
      }
    }
  };

  return (
    <div className={`${styles.tagsInputWrapper} ${className || ''}`}>
      <div className={styles.tagsList}>
        {tags.map(tag => (
          <span key={tag} className={sharedStyles.tag}>
            {tag}
            {!readOnly && (
              <button
                type="button"
                className={styles.tagRemove}
                onClick={() => onRemoveTag(tag)}
              >
                <X size={12} />
              </button>
            )}
          </span>
        ))}
      </div>
      {!readOnly && (
        <input
          id={id}
          type="text"
          className={styles.tagInput}
          value={newTag}
          onChange={(e) => setNewTag(e.target.value)}
          onKeyDown={handleKeyDown}
          placeholder={placeholder}
        />
      )}
    </div>
  );
};
