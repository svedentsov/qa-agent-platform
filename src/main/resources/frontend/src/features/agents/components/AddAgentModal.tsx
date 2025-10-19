import React, { FC, useState, FormEvent } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '../../../api';
import { Modal } from '../../../components/Modal';
import styles from './AddAgentModal.module.css';

/**
 * @interface AddAgentModalProps
 * @description Пропсы для модального окна добавления агента.
 */
interface AddAgentModalProps {
  isOpen: boolean;
  onClose: () => void;
}

/**
 * Модальное окно с формой для динамической регистрации нового агента.
 * @param {AddAgentModalProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const AddAgentModal: FC<AddAgentModalProps> = ({ isOpen, onClose }) => {
  const queryClient = useQueryClient();
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [implClass, setImplClass] = useState('');

  const addAgentMutation = useMutation({
    mutationFn: api.addAgent,
    onSuccess: () => {
      toast.success(`Агент "${name}" успешно зарегистрирован!`);
      queryClient.invalidateQueries({ queryKey: ['agents'] });
      onClose();
      // Очистка формы
      setName('');
      setDescription('');
      setImplClass('');
    },
    onError: (error: Error) => {
      toast.error(`Ошибка регистрации: ${error.message}`);
    },
  });

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    if (!name.trim() || !description.trim() || !implClass.trim()) {
      toast.error('Все поля обязательны для заполнения.');
      return;
    }
    addAgentMutation.mutate({ name, description, implementationClass: implClass });
  };

  return (
    <Modal isOpen={isOpen} onClose={onClose} title="Добавить нового агента">
      <form onSubmit={handleSubmit} className={styles.form}>
        <div className={styles.formGroup}>
          <label htmlFor="agent-name" className={styles.label}>Имя агента</label>
          <input
            id="agent-name"
            type="text"
            value={name}
            onChange={(e) => setName(e.target.value)}
            className={styles.input}
            placeholder="например, my-custom-agent"
            required
          />
        </div>
        <div className={styles.formGroup}>
          <label htmlFor="agent-desc" className={styles.label}>Описание</label>
          <textarea
            id="agent-desc"
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            className={styles.textarea}
            placeholder="Что делает этот агент?"
            required
          />
        </div>
        <div className={styles.formGroup}>
          <label htmlFor="agent-class" className={styles.label}>Полное имя класса</label>
          <input
            id="agent-class"
            type="text"
            value={implClass}
            onChange={(e) => setImplClass(e.target.value)}
            className={styles.input}
            placeholder="com.example.agent.MyCustomAgent"
            required
          />
        </div>
        <div className={styles.formActions}>
          <button type="button" onClick={onClose} className={styles.cancelButton}>Отмена</button>
          <button type="submit" disabled={addAgentMutation.isPending} className={styles.submitButton}>
            {addAgentMutation.isPending ? 'Добавление...' : 'Добавить'}
          </button>
        </div>
      </form>
    </Modal>
  );
};
