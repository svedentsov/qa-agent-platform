import { useEffect, useState } from 'react';
import { Modal } from '../../../components/Modal';
import { authApi, AuthApiError } from '../../auth/authApi';
import { useAuthStore } from '../../../state/useUserStore';
import styles from '../IamManagement.module.css';

interface ReauthenticateDialogProps {
  open: boolean;
  actionLabel: string;
  onClose: () => void;
  onAuthenticated: () => void | Promise<void>;
}

export const ReauthenticateDialog = ({ open, actionLabel, onClose, onAuthenticated }: ReauthenticateDialogProps) => {
  const setAuthenticatedUser = useAuthStore((state) => state.setAuthenticatedUser);
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (!open) {
      setPassword('');
      setError('');
      setSubmitting(false);
    }
  }, [open]);

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    const credential = password;
    setPassword('');
    setError('');
    setSubmitting(true);
    try {
      const profile = await authApi.reauthenticate(credential);
      setAuthenticatedUser(profile);
      await onAuthenticated();
      onClose();
    } catch (requestError) {
      const message = requestError instanceof AuthApiError
        ? requestError.message
        : 'Не удалось подтвердить личность.';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Modal
      isOpen={open}
      onClose={onClose}
      title="Подтвердите действие"
      maxWidth="460px"
    >
      <form className={styles.modalForm} onSubmit={submit}>
        <p>
          Для действия «{actionLabel}» требуется свежая аутентификация. Введите свой текущий пароль.
        </p>
        <label className={styles.field}>
          Текущий пароль
          <input
            type="password"
            autoComplete="current-password"
            value={password}
            onChange={(event) => setPassword(event.target.value)}
            required
            disabled={submitting}
          />
        </label>
        <div className={styles.errorText} role="alert" aria-live="assertive">{error}</div>
        <div className={styles.modalActions}>
          <button type="button" className={styles.secondaryButton} onClick={onClose} disabled={submitting}>Отмена</button>
          <button type="submit" className={styles.primaryButton} disabled={submitting || !password}>
            {submitting ? 'Проверяем…' : 'Подтвердить'}
          </button>
        </div>
      </form>
    </Modal>
  );
};
