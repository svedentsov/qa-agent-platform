import React, { FC, useRef, useEffect, useState } from 'react';
import { useSlidingHighlight } from '../hooks/useSlidingHighlight';
import styles from './ToggleGroup.module.css';

export interface ToggleOption {
  id: string;
  label: string;
}

export interface ToggleGroupProps {
  options: ToggleOption[];
  activeOption: string;
  onChange: (optionId: string) => void;
  className?: string;
}

export const ToggleGroup: FC<ToggleGroupProps> = ({
  options,
  activeOption,
  onChange,
  className
}) => {
  const containerRef = useRef<HTMLDivElement>(null);
  const [highlightKey, setHighlightKey] = useState(0);
  
  // Используем хук для подсветки
  const highlightStyle = useSlidingHighlight(
    containerRef, 
    activeOption, 
    { direction: 'horizontal' },
    [activeOption, highlightKey]
  );

  // Обновляем подсветку при изменении activeOption
  useEffect(() => {
    setHighlightKey(prev => prev + 1);
  }, [activeOption]);

  return (
    <div 
      ref={containerRef}
      className={`${styles.toggleGroup} ${className || ''}`} 
      role="group"
    >
      <div 
        className={styles.toggleHighlight} 
        style={highlightStyle} 
        aria-hidden="true" 
      />
      {options.map((option) => (
        <button
          key={option.id}
          data-highlight-id={option.id}
          role="radio"
          aria-checked={activeOption === option.id}
          className={`${styles.toggleButton} ${activeOption === option.id ? styles.toggleButtonActive : ''}`}
          onClick={() => onChange(option.id)}
        >
          {option.label}
        </button>
      ))}
    </div>
  );
};