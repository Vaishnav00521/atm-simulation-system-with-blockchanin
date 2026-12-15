import { createContext, useContext } from 'react';

/** Display preferences shared by every screen. */
export const GlobalContext = createContext({ privacyMode: false });

export const useGlobal = () => useContext(GlobalContext);
