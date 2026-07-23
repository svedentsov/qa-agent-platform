import type { ReactNode } from 'react';
import {
  Button,
  MessageBar,
  MessageBarActions,
  MessageBarBody,
  Spinner,
  Text,
} from '@fluentui/react-components';
import {
  ErrorCircleRegular,
  SearchRegular,
  SparkleRegular,
} from '@fluentui/react-icons';
import styles from './AppFluent.module.css';

type AppPageStateKind = 'loading' | 'empty' | 'no-results' | 'error';

interface AppPageStateProps {
  kind: AppPageStateKind;
  title?: string;
  description?: ReactNode;
  actionLabel?: string;
  onAction?: () => void;
  action?: ReactNode;
  className?: string;
}

const defaults: Record<Exclude<AppPageStateKind, 'loading'>, { title: string; description: string }> = {
  empty: { title: 'Данных пока нет', description: 'Здесь появятся данные после первого действия или загрузки.' },
  'no-results': { title: 'Ничего не найдено', description: 'Измените условия поиска или сбросьте фильтры.' },
  error: { title: 'Не удалось загрузить данные', description: 'Повторите попытку. Если ошибка сохраняется, обратитесь к администратору.' },
};

export const AppPageState = ({
  kind,
  title,
  description,
  actionLabel,
  onAction,
  action,
  className = '',
}: AppPageStateProps) => {
  if (kind === 'loading') {
    return (
      <div className={`${styles.pageState} ${className}`.trim()} role="status" aria-live="polite">
        <Spinner label={title ?? 'Загружаем данные…'} size="medium" />
      </div>
    );
  }

  const copy = defaults[kind];
  const resolvedTitle = title ?? copy.title;
  const resolvedDescription = description ?? copy.description;
  const resolvedAction = action ?? (actionLabel && onAction
    ? <Button appearance={kind === 'error' ? 'primary' : 'secondary'} onClick={onAction}>{actionLabel}</Button>
    : null);

  if (kind === 'error') {
    return (
      <div className={`${styles.pageState} ${className}`.trim()}>
        <MessageBar intent="error" className={styles.messageBar}>
          <MessageBarBody>
            <Text as="h2" size={400} weight="semibold">{resolvedTitle}</Text>
            {resolvedDescription}
          </MessageBarBody>
          {resolvedAction && <MessageBarActions>{resolvedAction}</MessageBarActions>}
        </MessageBar>
      </div>
    );
  }

  const Icon = kind === 'no-results' ? SearchRegular : SparkleRegular;
  return (
    <div className={`${styles.pageState} ${className}`.trim()} role="status">
      <Icon fontSize={32} aria-hidden="true" />
      <div className={styles.pageStateText}>
        <Text as="h2" size={400} weight="semibold">{resolvedTitle}</Text>
        <Text size={300}>{resolvedDescription}</Text>
      </div>
      {resolvedAction}
    </div>
  );
};

export const AppInlineErrorIcon = ErrorCircleRegular;
