import { useEffect, useState } from "react";
import { cafeInsightApi } from "../models/cafeInsightApi";

/** Restores the server session after refresh. Passwords are never kept in browser storage. */
export function useAuthController() {
  const [account, setAccount] = useState(null);
  const [checking, setChecking] = useState(true);

  useEffect(() => {
    let active = true;
    cafeInsightApi.currentAccount()
      .then(async response => response.ok ? response.json() : null)
      .then(result => { if (active) setAccount(result); })
      .catch(() => { if (active) setAccount(null); })
      .finally(() => { if (active) setChecking(false); });
    return () => { active = false; };
  }, []);

  async function login(email, password) {
    const response = await cafeInsightApi.login(email, password);
    if (!response.ok) throw new Error(response.status === 401 ? "이메일 또는 비밀번호를 확인하세요." : "로그인 서버에 연결하지 못했습니다.");
    const result = await response.json();
    setAccount(result);
    return result;
  }

  async function logout() {
    try { await cafeInsightApi.logout(); } finally { setAccount(null); }
  }

  return { account, checking, login, logout };
}
