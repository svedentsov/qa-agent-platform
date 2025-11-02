import React, { FC, useRef } from 'react';
import { FileText } from 'lucide-react';
import { CodeBlock } from './CodeBlock';
import { useSuperellipse } from '../../../hooks/useSuperellipse';
import containerStyles from '../../../components/SuperellipseContainer.module.css';
import styles from './QueryFormationSteps.module.css';

/**
 * @interface PromptInspectorProps
 * @description Пропсы для компонента PromptInspector.
 */
interface PromptInspectorProps {
  /** @param {string} prompt - Полный текст промпта для отображения. */
  prompt: string;
}

/**
 * Компонент, который отображает финальный промпт, отправленный в LLM.
 * Использует стандартный HTML-элемент `<details>` для создания раскрывающегося
 * блока, что является семантичным и доступным решением.
 *
 * @param {PromptInspectorProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент.
 */
export const PromptInspector: FC<PromptInspectorProps> = ({ prompt }) => {
  const detailsRef = useRef<HTMLDetailsElement>(null);
  const summaryRef = useRef<HTMLElement>(null);
  useSuperellipse(detailsRef);
  useSuperellipse(summaryRef);


  return (
    <details ref={detailsRef} className={`${styles.details} ${containerStyles.container}`}>
      <summary ref={summaryRef} className={`${styles.summary} ${containerStyles.container}`}>
        <FileText size={16} />
        <span>Показать промпт</span>
      </summary>
      <div className={styles.stepsContainer}>
        <CodeBlock language="markdown">{prompt}</CodeBlock>
      </div>
    </details>
  );
};
