import { createContext, useCallback, useContext, type ReactNode } from 'react';
import {
  Button,
  Toast,
  ToastBody,
  ToastFooter,
  ToastTitle,
  Toaster,
  useToastController,
  type ToastIntent,
} from '@fluentui/react-components';

const APP_TOASTER_ID = 'qa-agent-platform-toaster';

interface AppToastOptions {
  body?: ReactNode;
  intent?: ToastIntent;
  timeout?: number;
  actionLabel?: string;
  onAction?: () => void;
}

interface AppToastContextValue {
  notify: (title: ReactNode, options?: AppToastOptions) => void;
}

const AppToastContext = createContext<AppToastContextValue | null>(null);

const AppToastDispatcher = ({ children }: { children: ReactNode }) => {
  const { dispatchToast } = useToastController(APP_TOASTER_ID);
  const notify = useCallback((title: ReactNode, options: AppToastOptions = {}) => {
    dispatchToast(
      <Toast>
        <ToastTitle>{title}</ToastTitle>
        {options.body && <ToastBody>{options.body}</ToastBody>}
        {options.actionLabel && options.onAction && (
          <ToastFooter>
            <Button appearance="transparent" onClick={options.onAction}>{options.actionLabel}</Button>
          </ToastFooter>
        )}
      </Toast>,
      {
        intent: options.intent ?? 'success',
        timeout: options.timeout ?? 5000,
      },
    );
  }, [dispatchToast]);

  return <AppToastContext.Provider value={{ notify }}>{children}</AppToastContext.Provider>;
};

export const AppToastProvider = ({ children }: { children: ReactNode }) => (
  <>
    <AppToastDispatcher>{children}</AppToastDispatcher>
    <Toaster toasterId={APP_TOASTER_ID} position="bottom-end" pauseOnHover pauseOnWindowBlur />
  </>
);

export const useAppToast = () => {
  const context = useContext(AppToastContext);
  if (!context) throw new Error('useAppToast должен использоваться внутри AppToastProvider');
  return context;
};

