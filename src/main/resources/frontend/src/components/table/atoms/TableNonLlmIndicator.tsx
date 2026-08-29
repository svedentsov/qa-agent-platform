import { BotOff } from 'lucide-react';
import type { HTMLAttributes } from 'react';
import styles from '../styles/Table.module.css';

const DEFAULT_LABEL = 'Проверка выполнена без LLM';

export interface TableNonLlmIndicatorProps extends Omit<
  HTMLAttributes<HTMLSpanElement>,
  'children'
> {
  label?: string;
}

export const TableNonLlmIndicator = ({
  className = '',
  label = DEFAULT_LABEL,
  title,
  ...props
}: TableNonLlmIndicatorProps) => (
  <span
    {...props}
    className={`${styles.nonLlmIndicator} ${className}`.trim()}
    role="img"
    aria-label={label}
    title={title ?? label}
    data-table-non-llm-indicator="true"
  >
    <BotOff size={16} aria-hidden="true" />
  </span>
);

export default TableNonLlmIndicator;
