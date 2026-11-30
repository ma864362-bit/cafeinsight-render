import { useCallback, useEffect, useRef, useState } from "react";
import { cafeInsightApi } from "../models/cafeInsightApi";

/** Keeps the navigation badge current even when the message page is closed. */
export function useMessageUnreadController(account) {
  const [unreadCount, setUnreadCount] = useState(0);
  const email = account?.email;
  const activeEmail = useRef(email);
  activeEmail.current = email;
  const refresh = useCallback(async () => {
    if (!email) { setUnreadCount(0); return; }
    try {
      const response = await cafeInsightApi.getMessageStores();
      if (!response.ok) return;
      const data = await response.json();
      if (activeEmail.current === email) {
        setUnreadCount((data.stores || []).reduce((sum, store) => sum + Number(store.unreadCount || 0), 0));
      }
    } catch { /* The message page displays connection errors. */ }
  }, [email]);

  useEffect(() => {
    if (!email) { setUnreadCount(0); return undefined; }
    void refresh();
    const timer = window.setInterval(refresh, 10000);
    const onReturn = () => { if (!document.hidden) void refresh(); };
    document.addEventListener("visibilitychange", onReturn);
    window.addEventListener("focus", onReturn);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", onReturn);
      window.removeEventListener("focus", onReturn);
    };
  }, [email, refresh]);

  return { unreadCount, refresh };
}
