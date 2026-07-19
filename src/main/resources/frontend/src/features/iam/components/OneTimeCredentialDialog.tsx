import { useState } from 'react';
import { Check, Copy, KeyRound, TriangleAlert } from 'lucide-react';
import { Modal } from '../../../components/Modal';
import styles from '../IamManagement.module.css';

interface OneTimeCredentialDialogProps {
  open: boolean;
  username: string;
  temporaryPassword: string;
  expiresAt: string;
  onClose: () => void;
}

export const OneTimeCredentialDialog = ({
  open,
  username,
  temporaryPassword,
  expiresAt,
  onClose,
}: OneTimeCredentialDialogProps) => {
  const [copied, setCopied] = useState(false);

  const copy = async () => {
    await navigator.clipboard.writeText(temporaryPassword);
    setCopied(true);
    window.setTimeout(() => setCopied(false), 1500);
  };

  return (
    <Modal isOpen={open} onClose={onClose} title="Временный пароль создан" maxWidth="560px">
      <div className={styles.secretDialog}>
        <div className={styles.warningBox} role="status">
          <TriangleAlert size={20} />
          <div>
            <strong>Показывается только один раз</strong>
            <p>Передайте пароль пользователю по защищённому каналу. После закрытия он будет удалён из интерфейса.</p>
          </div>
        </div>
        <dl className={styles.secretDetails}>
          <div><dt>Логин</dt><dd>{username}</dd></div>
          <div><dt>Действует до</dt><dd>{new Date(expiresAt).toLocaleString('ru-RU')}</dd></div>
        </dl>
        <div className={styles.secretValue}>
          <KeyRound size={18} aria-hidden="true" />
          <code>{temporaryPassword}</code>
          <button type="button" onClick={copy} aria-label="Скопировать временный пароль">
            {copied ? <Check size={18} /> : <Copy size={18} />}
          </button>
        </div>
        <button type="button" className={styles.primaryButton} onClick={onClose}>Я сохранил пароль</button>
      </div>
    </Modal>
  );
};
