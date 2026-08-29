import { useEffect, useState } from 'react';
import { Button, Field, Input, Modal } from '../../../components';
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
      onClose={() => !submitting && onClose()}
      title="Подтвердите действие"
      maxWidth="460px"
      footer={(
        <>
          <Button variant="secondary" onClick={onClose} disabled={submitting}>Отмена</Button>
          <Button variant="primary" type="submit" form="reauthenticate-form" loading={submitting} disabled={!password}>
            {submitting ? 'Проверяем…' : 'Подтвердить'}
          </Button>
        </>
      )}
    >
      <form id="reauthenticate-form" className={styles.modalForm} onSubmit={submit}>
        <p>
          Для действия «{actionLabel}» требуется свежая аутентификация. Введите свой текущий пароль.
        </p>
        <Field label="Текущий пароль" required className={styles.field} error={error || undefined}>
          <Input
            aria-label="Текущий пароль"
            type="password"
            autoComplete="current-password"
            value={password}
            onChange={(event) => setPassword(event.target.value)}
            required
            disabled={submitting}
          />
        </Field>
      </form>
    </Modal>
  );
};
