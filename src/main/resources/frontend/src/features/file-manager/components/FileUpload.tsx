import React, { FC, useRef, ChangeEvent } from 'react';
import { Upload } from 'lucide-react';
import styles from './FileManagerPageToolbar.module.css';

/**
 * @interface FileUploadProps
 * @description Пропсы для компонента FileUpload.
 */
interface FileUploadProps {
  /** @param {(files: File[]) => void} onUpload - Колбэк, вызываемый при выборе файлов. Принимает массив файлов. */
  onUpload: (files: File[]) => void;
  /** @param {boolean} isUploading - Флаг, указывающий на процесс загрузки. */
  isUploading: boolean;
  /** @param {boolean} isDragging - Флаг, указывающий, что над страницей происходит перетаскивание файла. */
  isDragging: boolean;
}

/**
 * Презентационный компонент для загрузки файлов.
 * Инкапсулирует логику взаимодействия с файловой системой и визуальное состояние кнопки загрузки.
 * Теперь не управляет состоянием перетаскивания, а только отображает его.
 *
 * @param {FileUploadProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент.
 */
export const FileUpload: FC<FileUploadProps> = ({ onUpload, isUploading, isDragging }) => {
  const fileInputRef = useRef<HTMLInputElement>(null);

  const handleFiles = (files: FileList | null) => {
    if (files && files.length > 0) {
      onUpload(Array.from(files));
    }
  };

  const handleFileChange = (event: ChangeEvent<HTMLInputElement>) => {
    handleFiles(event.target.files);
  };

  // Компонент больше не обрабатывает события drag-n-drop, они обрабатываются на уровне страницы.
  // Он только использует флаг isDragging для визуальной обратной связи.
  return (
    <>
      <input
        type="file"
        multiple
        ref={fileInputRef}
        onChange={handleFileChange}
        style={{ display: 'none' }}
        accept=".txt,.md,.json,.csv,.pdf,.docx,.doc,.java,.log,.xml,.yaml,.yml"
        disabled={isUploading}
      />
      <div className={`${styles.dropzone} ${isDragging ? styles.dragging : ''}`}>
        <button
          className={styles.uploadButton}
          onClick={() => fileInputRef.current?.click()}
          disabled={isUploading}
        >
          <Upload size={16} />
          {isUploading ? 'Загрузка...' : 'Загрузить файлы'}
        </button>
      </div>
    </>
  );
};
