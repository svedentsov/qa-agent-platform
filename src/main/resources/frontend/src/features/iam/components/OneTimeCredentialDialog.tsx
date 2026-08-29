import { useState } from 'react';
import { Check, Copy, KeyRound, TriangleAlert } from 'lucide-react';
import { Button, Modal } from '../../../components';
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
  const [copyError, setCopyError] = useState('');

  const copy = async () => {
    setCopyError('');
    try {
      if (!navigator.clipboard?.writeText) {
        throw new Error('Clipboard API is unavailable');
      }
      await navigator.clipboard.writeText(temporaryPassword);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1500);
    } catch {
      setCopied(false);
      setCopyError('Не удалось скопировать пароль. Выделите его вручную.');
    }
  };

  return (
    <Modal
      isOpen={open}
      onClose={onClose}
      title="Временный пароль создан"
      maxWidth="560px"
      footer={<Button variant="primary" onClick={onClose}>Я сохранил пароль</Button>}
    >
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
          <Button
            variant="ghost"
            iconOnly
            icon={copied ? <Check size={18} /> : <Copy size={18} />}
            onClick={copy}
            aria-label={copied ? 'Временный пароль скопирован' : 'Скопировать временный пароль'}
          >
            {copied ? 'Скопировано' : 'Скопировать'}
          </Button>
        </div>
        {copyError && <p className={styles.errorText} role="alert">{copyError}</p>}
      </div>
    </Modal>
  );
};
