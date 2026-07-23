import { useEffect, useState } from 'react';
import { Button, Field, Input } from '@fluentui/react-components';
import { AppDialog } from '../../../components/fluent/AppDialog';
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
    <AppDialog
      open={open}
      onOpenChange={(nextOpen) => !nextOpen && !submitting && onClose()}
      title="Подтвердите действие"
      width={460}
      actions={(
        <>
          <Button appearance="secondary" onClick={onClose} disabled={submitting}>Отмена</Button>
          <Button appearance="primary" type="submit" form="reauthenticate-form" disabled={submitting || !password}>
            {submitting ? 'Проверяем…' : 'Подтвердить'}
          </Button>
        </>
      )}
    >
      <form id="reauthenticate-form" className={styles.modalForm} onSubmit={submit}>
        <p>
          Для действия «{actionLabel}» требуется свежая аутентификация. Введите свой текущий пароль.
        </p>
        <Field label="Текущий пароль" required>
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
        <div className={styles.errorText} role="alert" aria-live="assertive">{error}</div>
      </form>
    </AppDialog>
  );
};
