import { createContext } from 'react';

export const DetailsDrawerActionBarPortalContext = createContext<
HTMLElement | null | undefined
>(undefined);
