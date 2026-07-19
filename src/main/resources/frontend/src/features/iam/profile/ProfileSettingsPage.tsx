import { useState } from 'react';
import { KeyRound, UserRound } from 'lucide-react';
import { UiSettingsPanel } from '../../settings/features/UiSettingsPanel';
import { authApi, AuthApiError } from '../../auth/authApi';
import { createLoginPath } from '../../auth/authNavigation';
import { clearAuthenticatedClientState } from '../../auth/clearAuthenticatedState';
import { useRouter } from '../../../hooks/useRouter';
import { queryClient } from '../../../queryClient';
import { useAuthStore } from '../../../state/useUserStore';
import {
  PASSWORD_INPUT_MAX_LENGTH,
  PASSWORD_MIN_LENGTH,
  PASSWORD_POLICY_HINT,
  passwordLengthError,
} from '../../auth/passwordPolicy';
import styles from '../IamManagement.module.css';

export const ProfileSettingsPage = () => {
  const user = useAuthStore((state) => state.user);
  const setAuthenticatedUser = useAuthStore((state) => state.setAuthenticatedUser);
  const markAnonymous = useAuthStore((state) => state.markAnonymous);
  const { replace } = useRouter();
  const [displayName, setDisplayName] = useState(user?.name ?? '');
  const [profileError, setProfileError] = useState('');
  const [profileMessage, setProfileMessage] = useState('');
  const [profileSubmitting, setProfileSubmitting] = useState(false);
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const saveProfile = async (event: React.FormEvent) => {
    event.preventDefault();
    const normalizedDisplayName = displayName.trim();
    setProfileError('');
    setProfileMessage('');
    if (!normalizedDisplayName) {
      setProfileError('Укажите отображаемое имя.');
      return;
    }
    setProfileSubmitting(true);
    try {
      const profile = await authApi.updateProfile({ displayName: normalizedDisplayName });
      setAuthenticatedUser(profile);
      setDisplayName(profile.displayName ?? normalizedDisplayName);
      setProfileMessage('Профиль обновлён.');
    } catch (requestError) {
      setProfileError(requestError instanceof AuthApiError
        ? requestError.message
        : 'Не удалось обновить профиль.');
    } finally {
      setProfileSubmitting(false);
    }
  };

  const changePassword = async (event: React.FormEvent) => {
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
      markAnonymous(null);
      replace(createLoginPath('/welcome', '', 'password-changed'));
    } catch (requestError) {
      setError(requestError instanceof AuthApiError
        ? requestError.message
        : 'Не удалось изменить пароль.');
    } finally {
      credentials.currentPassword = '';
      credentials.newPassword = '';
      setSubmitting(false);
    }
  };

  return (
    <div className={styles.page}>
      <header className={styles.pageHeader}>
        <div>
          <p className={styles.eyebrow}>Личные настройки</p>
          <h1>Профиль</h1>
          <p>Внешний вид, данные текущей учётной записи и пароль.</p>
        </div>
      </header>
      <section className={styles.panel}>
        <div className={styles.panelHeading}>
          <div>
            <h2><UserRound size={20} /> Учётная запись</h2>
            <p>Identity и полномочия всегда поступают из защищённой серверной сессии.</p>
          </div>
        </div>
        <form className={styles.profileForm} onSubmit={saveProfile}>
          <label className={styles.field}>
            Отображаемое имя
            <input
              type="text"
              aria-label="Отображаемое имя"
              autoComplete="name"
              maxLength={200}
              value={displayName}
              onChange={(event) => setDisplayName(event.target.value)}
              required
              disabled={profileSubmitting}
            />
            <small>Логин, email, роли и статус меняются только администратором.</small>
          </label>
          <div className={styles.errorText} role="alert" aria-live="assertive">{profileError}</div>
          <div className={styles.successText} role="status" aria-live="polite">{profileMessage}</div>
          <button
            type="submit"
            className={styles.primaryButton}
            disabled={profileSubmitting || !displayName.trim() || displayName.trim() === user?.name}
          >
            {profileSubmitting ? 'Сохраняем…' : 'Сохранить имя'}
          </button>
        </form>
        <dl className={styles.metadataGrid}>
          <div><dt>Логин</dt><dd>{user?.username ?? '—'}</dd></div>
          <div><dt>Email</dt><dd>{user?.email ?? '—'}</dd></div>
          <div><dt>Роли</dt><dd>{user?.roles?.join(', ') || '—'}</dd></div>
        </dl>
      </section>
      <section className={styles.panel}>
        <div className={styles.panelHeading}>
          <div>
            <h2>Интерфейс</h2>
            <p>Эти настройки хранятся локально и не влияют на полномочия.</p>
          </div>
        </div>
        <UiSettingsPanel />
      </section>
      <section className={styles.panel}>
        <div className={styles.panelHeading}>
          <div>
            <h2><KeyRound size={20} /> Смена пароля</h2>
            <p>После изменения все сессии, включая текущую, будут завершены.</p>
          </div>
        </div>
        <form className={styles.passwordForm} onSubmit={changePassword}>
          <label className={styles.field}>
            Текущий пароль
            <input
              type="password"
              autoComplete="current-password"
              value={currentPassword}
              onChange={(event) => setCurrentPassword(event.target.value)}
              required
              disabled={submitting}
            />
          </label>
          <label className={styles.field}>
            Новый пароль
            <input
              type="password"
              autoComplete="new-password"
              minLength={PASSWORD_MIN_LENGTH}
              maxLength={PASSWORD_INPUT_MAX_LENGTH}
              value={newPassword}
              onChange={(event) => setNewPassword(event.target.value)}
              required
              disabled={submitting}
            />
            <small>{PASSWORD_POLICY_HINT}</small>
          </label>
          <label className={styles.field}>
            Повторите пароль
            <input
              type="password"
              autoComplete="new-password"
              maxLength={PASSWORD_INPUT_MAX_LENGTH}
              value={confirmation}
              onChange={(event) => setConfirmation(event.target.value)}
              required
              disabled={submitting}
            />
          </label>
          <div className={styles.errorText} role="alert" aria-live="assertive">{error}</div>
          <button type="submit" className={styles.primaryButton} disabled={submitting}>
            {submitting ? 'Меняем…' : 'Изменить пароль'}
          </button>
        </form>
      </section>
    </div>
  );
};
