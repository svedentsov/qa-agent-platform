import { useState } from 'react';
import { Button } from '@fluentui/react-components';
import { Check, Copy, KeyRound, TriangleAlert } from 'lucide-react';
import { AppDialog } from '../../../components/fluent/AppDialog';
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
    <AppDialog
      open={open}
      onOpenChange={(nextOpen) => !nextOpen && onClose()}
      title="Временный пароль создан"
      width={560}
      actions={<Button appearance="primary" onClick={onClose}>Я сохранил пароль</Button>}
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
          <Button appearance="subtle" onClick={copy} aria-label="Скопировать временный пароль">
            {copied ? <Check size={18} /> : <Copy size={18} />}
          </Button>
        </div>
      </div>
    </AppDialog>
  );
};
