import { useEffect, useRef, useState } from "react";
import { cafeInsightApi } from "../models/cafeInsightApi";

const AUTH_TAB_KEY = "cafe-insight-auth-tab";

export function isReloadNavigation() {
  return window.performance.getEntriesByType("navigation")[0]?.type === "reload";
}

function canRestoreSession() {
  try { return isReloadNavigation() && window.sessionStorage.getItem(AUTH_TAB_KEY) === "1"; }
  catch { return false; }
}

function setTabSession(active) {
  try {
    if (active) window.sessionStorage.setItem(AUTH_TAB_KEY, "1");
    else window.sessionStorage.removeItem(AUTH_TAB_KEY);
  } catch { /* 저장소를 사용할 수 없으면 새로고침 시 다시 로그인합니다. */ }
}

/** A fresh visit starts logged out; only a refresh restores the server session. */
export function useAuthController() {
  const [account, setAccount] = useState(null);
  const [checking, setChecking] = useState(canRestoreSession);
  const resetPromise = useRef(null);

  useEffect(() => {
    let active = true;
    if (!canRestoreSession()) {
      setTabSession(false);
      if (!resetPromise.current) resetPromise.current = cafeInsightApi.logout().catch(() => {});
      setChecking(false);
      return () => { active = false; };
    }
    cafeInsightApi.currentAccount()
      .then(async response => response.ok ? response.json() : null)
      .then(result => { if (active) { setAccount(result); if (!result) setTabSession(false); } })
      .catch(() => { if (active) { setAccount(null); setTabSession(false); } })
      .finally(() => { if (active) setChecking(false); });
    return () => { active = false; };
  }, []);

  async function login(email, password) {
    if (resetPromise.current) await resetPromise.current;
    const response = await cafeInsightApi.login(email, password);
    if (!response.ok) throw new Error(response.status === 401 ? "이메일 또는 비밀번호를 확인하세요." : "로그인 서버에 연결하지 못했습니다.");
    const result = await response.json();
    setTabSession(true);
    setAccount(result);
    return result;
  }

  async function logout() {
    setTabSession(false);
    try { await cafeInsightApi.logout(); } finally { setAccount(null); }
  }

  return { account, checking, login, logout };
}
