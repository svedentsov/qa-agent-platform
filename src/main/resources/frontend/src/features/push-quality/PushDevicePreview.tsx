import { Button } from '@fluentui/react-components';
import React, { useEffect, useMemo, useState } from 'react';
import styles from './PushQualityPage.module.css';

type DeviceMode = 'ANDROID_COLLAPSED' | 'ANDROID_EXPANDED' | 'IOS_LOCK';
type PreviewTheme = 'light' | 'dark';
type PreviewSize = 'compact' | 'regular' | 'large';
type GraphemeSegmenter = {
  segment: (value: string) => Iterable<unknown>;
};
type GraphemeSegmenterConstructor = new (
  locales?: string | string[],
  options?: { granularity: 'grapheme' },
) => GraphemeSegmenter;

type Props = {
  title: string;
  description: string;
  initialPlatform: 'ANDROID' | 'IOS';
};

const graphemeCount = (value: string): number => {
  const Segmenter = (Intl as unknown as {
    Segmenter?: GraphemeSegmenterConstructor;
  }).Segmenter;
  if (Segmenter) {
    return Array.from(new Segmenter(undefined, {
      granularity: 'grapheme',
    }).segment(value)).length;
  }
  return Array.from(value).length;
};

const utf8Bytes = (value: string): number => new TextEncoder()
  .encode(value)
  .byteLength;

const previewThresholds = (
  mode: DeviceMode,
  size: PreviewSize,
): { title: number; description: number } | null => {
  if (mode === 'ANDROID_EXPANDED') return null;
  const adjustment = size === 'compact' ? -8 : size === 'large' ? 8 : 0;
  return mode === 'IOS_LOCK'
    ? { title: 42 + adjustment, description: 96 + adjustment * 2 }
    : { title: 34 + adjustment, description: 76 + adjustment * 2 };
};

export const PushDevicePreview: React.FC<Props> = ({
  title,
  description,
  initialPlatform,
}) => {
  const [mode, setMode] = useState<DeviceMode>(
    initialPlatform === 'IOS' ? 'IOS_LOCK' : 'ANDROID_COLLAPSED',
  );
  const [theme, setTheme] = useState<PreviewTheme>('light');
  const [size, setSize] = useState<PreviewSize>('regular');

  useEffect(() => {
    setMode(initialPlatform === 'IOS' ? 'IOS_LOCK' : 'ANDROID_COLLAPSED');
  }, [initialPlatform]);

  const metrics = useMemo(() => ({
    titleGraphemes: graphemeCount(title),
    titleBytes: utf8Bytes(title),
    descriptionGraphemes: graphemeCount(description),
    descriptionBytes: utf8Bytes(description),
  }), [description, title]);
  const thresholds = previewThresholds(mode, size);
  const simulatedTruncation = thresholds != null && (
    metrics.titleGraphemes > thresholds.title
    || metrics.descriptionGraphemes > thresholds.description
  );

  return (
    <section
      className={styles.devicePreview}
      aria-label="Предпросмотр на устройстве"
    >
      <div className={styles.previewControls}>
        <div role="group" aria-label="Режим устройства">
          <Button
            appearance={mode === 'ANDROID_COLLAPSED'
              ? 'primary'
              : 'secondary'}
            onClick={() => setMode('ANDROID_COLLAPSED')}
          >
            Android, свёрнуто
          </Button>
          <Button
            appearance={mode === 'ANDROID_EXPANDED'
              ? 'primary'
              : 'secondary'}
            onClick={() => setMode('ANDROID_EXPANDED')}
          >
            Android, развёрнуто
          </Button>
          <Button
            appearance={mode === 'IOS_LOCK' ? 'primary' : 'secondary'}
            onClick={() => setMode('IOS_LOCK')}
          >
            Экран блокировки iOS
          </Button>
        </div>
        <div role="group" aria-label="Тема предпросмотра">
          <Button
            appearance={theme === 'light' ? 'primary' : 'secondary'}
            onClick={() => setTheme('light')}
          >
            Светлая
          </Button>
          <Button
            appearance={theme === 'dark' ? 'primary' : 'secondary'}
            onClick={() => setTheme('dark')}
          >
            Тёмная
          </Button>
        </div>
        <label>
          <span>Размер экрана</span>
          <select
            aria-label="Размер экрана предпросмотра"
            value={size}
            onChange={(event) => setSize(
              event.target.value as PreviewSize,
            )}
          >
            <option value="compact">Компактный · 360 px</option>
            <option value="regular">Обычный · 390 px</option>
            <option value="large">Большой · 430 px</option>
          </select>
        </label>
      </div>

      <div
        className={styles.deviceShell}
        data-device={mode}
        data-theme={theme}
        data-size={size}
      >
        <div className={styles.deviceStatus}>
          <span>09:41</span>
          <span>{mode === 'IOS_LOCK' ? '5G  ▰' : '●  ◒  ▰'}</span>
        </div>
        <div className={styles.notification}>
          <div className={styles.notificationHeader}>
            <span className={styles.notificationIcon}>QA</span>
            <strong>QA Platform</strong>
            <time>сейчас</time>
          </div>
          <strong className={styles.notificationTitle}>
            {title || 'Без заголовка'}
          </strong>
          <p className={styles.notificationBody}>
            {description || 'Без текста сообщения'}
          </p>
        </div>
      </div>

      <div className={styles.previewMetrics}>
        <span>
          Заголовок: {metrics.titleGraphemes} графем
          {' · '}{metrics.titleBytes} байт UTF-8
        </span>
        <span>
          Текст: {metrics.descriptionGraphemes} графем
          {' · '}{metrics.descriptionBytes} байт UTF-8
        </span>
      </div>

      {simulatedTruncation && (
        <p className={styles.truncationWarning} role="status">
          В выбранном макете показана возможная визуальная обрезка.
          Это симуляция макета, а не универсальное жёсткое ограничение
          провайдера.
        </p>
      )}
      {!simulatedTruncation && (
        <p className={styles.previewDisclaimer}>
          Предпросмотр имитирует макет устройства и не заменяет жёсткие
          ограничения провайдера из профиля оценки.
        </p>
      )}
    </section>
  );
};
