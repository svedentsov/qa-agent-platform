import { useState } from 'react';
import { KeyRound, LogOut, ShieldCheck } from 'lucide-react';
import { authApi, AuthApiError } from './authApi';
import { createLoginPath } from './authNavigation';
import { clearAuthenticatedClientState } from './clearAuthenticatedState';
import { useRouter } from '../../hooks/useRouter';
import { queryClient } from '../../queryClient';
import { useAuthStore } from '../../state/useUserStore';
import {
  PASSWORD_INPUT_MAX_LENGTH,
  PASSWORD_MIN_LENGTH,
  PASSWORD_POLICY_HINT,
  passwordLengthError,
} from './passwordPolicy';
import styles from './PasswordChangeGate.module.css';

export const PasswordChangeGate = () => {
  const user = useAuthStore((state) => state.user);
  const markAnonymous = useAuthStore((state) => state.markAnonymous);
  const logout = useAuthStore((state) => state.logout);
  const { replace } = useRouter();
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    setError('');
    const lengthError = passwordLengthError(newPassword);
    if (lengthError) {
      setError(lengthError);
      return;
    }
    if (newPassword !== confirmation) {
      setError('Подтверждение не совпадает с новым паролем.');
      return;
    }

    const credentials = { currentPassword, newPassword };
    setCurrentPassword('');
    setNewPassword('');
    setConfirmation('');
    setSubmitting(true);
    try {
      await authApi.changePassword(credentials);
      clearAuthenticatedClientState(queryClient);
      // Preserve the terminal reason in auth state as well as in the explicit URL.
      // Otherwise AppShell's anonymous redirect can race this replace and silently
      // remove the password-changed confirmation from the login page.
      markAnonymous('password-changed');
      replace(createLoginPath('/welcome', '', 'password-changed'));
    } catch (requestError) {
      setError(requestError instanceof AuthApiError
        ? requestError.message
        : 'Не удалось изменить пароль. Повторите попытку.');
    } finally {
      credentials.currentPassword = '';
      credentials.newPassword = '';
      setSubmitting(false);
    }
  };

  const signOut = async () => {
    try {
      await logout();
    } finally {
      clearAuthenticatedClientState(queryClient);
      replace(createLoginPath('/welcome', '', 'logged-out'));
    }
  };

  return (
    <main className={styles.page}>
      <section className={styles.card} aria-labelledby="password-change-title">
        <div className={styles.icon} aria-hidden="true"><ShieldCheck size={28} /></div>
        <h1 id="password-change-title">Задайте постоянный пароль</h1>
        <p>
          {user?.name ? `${user.name}, ` : ''}вход выполнен по одноразовому временному паролю.
          До его замены остальные разделы платформы недоступны.
        </p>
        <form onSubmit={submit} className={styles.form}>
          <label>
            Текущий временный пароль
            <input
              type="password"
              autoComplete="current-password"
              value={currentPassword}
              onChange={(event) => setCurrentPassword(event.target.value)}
              required
              disabled={submitting}
            />
          </label>
          <label>
            Новый пароль
            <input
              type="password"
              autoComplete="new-password"
              value={newPassword}
              onChange={(event) => setNewPassword(event.target.value)}
              minLength={PASSWORD_MIN_LENGTH}
              maxLength={PASSWORD_INPUT_MAX_LENGTH}
              required
              disabled={submitting}
              aria-describedby="password-policy"
            />
          </label>
          <p id="password-policy" className={styles.hint}>
            {PASSWORD_POLICY_HINT}
          </p>
          <label>
            Повторите новый пароль
            <input
              type="password"
              autoComplete="new-password"
              value={confirmation}
              onChange={(event) => setConfirmation(event.target.value)}
              required
              disabled={submitting}
            />
          </label>
          <div className={styles.message} role="alert" aria-live="assertive">{error}</div>
          <button type="submit" className={styles.primary} disabled={submitting}>
            <KeyRound size={18} /> {submitting ? 'Меняем пароль…' : 'Изменить пароль'}
          </button>
        </form>
        <button type="button" className={styles.logout} onClick={signOut} disabled={submitting}>
          <LogOut size={16} /> Выйти
        </button>
      </section>
    </main>
  );
};
