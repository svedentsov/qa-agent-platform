import { useUserStore } from '../../../../state/useUserStore';

export const getCurrentActor = (): string | undefined => {
  const user = useUserStore.getState().user;
  const actor = user?.email || user?.name || user?.id;
  return actor?.trim() || undefined;
};

export const withChangedBy = <T extends object>(payload: T): T & { changedBy?: string } => {
  const actor = getCurrentActor();
  return actor ? { ...payload, changedBy: actor } : payload;
};

export const withCreatedBy = <T extends object>(payload: T): T & { createdBy?: string } => {
  const actor = getCurrentActor();
  return actor ? { ...payload, createdBy: actor } : payload;
};
