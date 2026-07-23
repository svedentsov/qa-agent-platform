import { ShieldX } from 'lucide-react';
import { Button } from '@fluentui/react-components';
import { useSettingsDialogStore } from '../../../state/useSettingsDialogStore';
import styles from '../IamManagement.module.css';

export const AccessDenied = ({ permission }: { permission: string }) => {
  const openSettings = useSettingsDialogStore((state) => state.openSettings);
  return (
    <section className={styles.stateCard} role="alert">
      <ShieldX size={38} aria-hidden="true" />
      <h1>Недостаточно прав</h1>
      <p>Для этого раздела требуется право <code>{permission}</code> и роль администратора.</p>
      <Button appearance="secondary" type="button" className={styles.secondaryButton} onClick={openSettings}>
        Вернуться к личным настройкам
      </Button>
    </section>
  );
};
