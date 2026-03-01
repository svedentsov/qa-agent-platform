import React, { useState, useRef, useEffect } from 'react';
import { ChevronDown, Check } from 'lucide-react';
import styles from '../styles/Table.module.css';

export interface PaginationInfoDropdownProps {
  startItem: number;
  endItem: number;
  totalItems: number;
  pageSize: number;
  pageSizeOptions: number[];
  onPageSizeChange: (size: number) => void;
}

export const PaginationInfoDropdown: React.FC<PaginationInfoDropdownProps> = ({
  startItem,
  endItem,
  totalItems,
  pageSize,
  pageSizeOptions,
  onPageSizeChange,
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const [position, setPosition] = useState({ top: 0, left: 0 });
  const triggerRef = useRef<HTMLDivElement>(null);

  const handleToggle = () => {
    if (!isOpen && triggerRef.current) {
      const rect = triggerRef.current.getBoundingClientRect();
      setPosition({
        top: rect.bottom + 4,
        left: rect.left,
      });
    }
    setIsOpen(!isOpen);
  };

  const handleSelect = (size: number) => {
    onPageSizeChange(size);
    setIsOpen(false);
  };

  useEffect(() => {
    const handleClickOutside = (e: MouseEvent) => {
      if (
        triggerRef.current &&
        !triggerRef.current.contains(e.target as Node)
      ) {
        setIsOpen(false);
      }
    };

    if (isOpen) {
      document.addEventListener('mousedown', handleClickOutside);
    }

    return () => {
      document.removeEventListener('mousedown', handleClickOutside);
    };
  }, [isOpen]);

  return (
    <>
      <div
        ref={triggerRef}
        className={styles.paginationInfoTrigger}
        onClick={handleToggle}
      >
        <span className={styles.paginationInfoText}>
          {startItem}-{endItem} из {totalItems}
        </span>
        <ChevronDown
          className={`${styles.paginationInfoChevron} ${isOpen ? styles.open : ''}`}
        />
      </div>

      {isOpen && (
        <div
          className={styles.pageSizeDropdown}
          style={{ top: position.top, left: position.left }}
        >
          {pageSizeOptions.map((size) => (
            <button
              key={size}
              className={`${styles.pageSizeOption} ${pageSize === size ? styles.selected : ''}`}
              onClick={() => handleSelect(size)}
            >
              <span>{size} / стр</span>
              {pageSize === size && <Check size={14} />}
            </button>
          ))}
        </div>
      )}
    </>
  );
};

export default PaginationInfoDropdown;