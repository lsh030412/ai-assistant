import { createContext, useContext } from 'react';
import type { User } from './api/client';

/** 로그인한 사람. 로그인을 요구하지 않는 설치와 화면 테스트에서는 없다. */
export const SessionContext = createContext<{ user: User | null; signOut: () => void }>({
  user: null,
  signOut: () => {},
});

export const useSession = () => useContext(SessionContext);
