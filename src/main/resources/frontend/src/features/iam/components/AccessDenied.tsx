import { ShieldX } from 'lucide-react';
import { useSettingsDialogStore } from '../../../state/useSettingsDialogStore';
import styles from '../IamManagement.module.css';

export const AccessDenied = ({ permission }: { permission: string }) => {
  const openSettings = useSettingsDialogStore((state) => state.openSettings);
  return (
    <section className={styles.stateCard} role="alert">
      <ShieldX size={38} aria-hidden="true" />
      <h1>Недостаточно прав</h1>
      <p>Для этого раздела требуется право <code>{permission}</code> и роль администратора.</p>
      <button type="button" className={styles.secondaryButton} onClick={openSettings}>
        Вернуться к личным настройкам
      </button>
    </section>
  );
};
