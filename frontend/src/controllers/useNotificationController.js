import { useEffect, useState } from "react";
import { cafeInsightApi } from "../models/cafeInsightApi";
import { ensureDemoVisitDate } from "./useSalesController";

/** Controller: loads notifications, tracks unread items, and persists read actions. */
export function useNotificationController(isLoggedIn) {
  const [notifications, setNotifications] = useState([]);
  const [unreadCount, setUnreadCount] = useState(0);
  const [notificationError, setNotificationError] = useState("");
  const [newAlert, setNewAlert] = useState(null);

  useEffect(() => {
    if (!isLoggedIn) return undefined;
    let active = true;
    let pending = false;
    let refreshAfterPending = false;
    let timer;
    let hasInitialSnapshot = false;
    let knownIds = new Set();
    const load = async () => {
      if (pending) { refreshAfterPending = true; return; }
      pending = true;
      try {
        await ensureDemoVisitDate();
        const response = await cafeInsightApi.getNotifications();
        if (!response.ok) throw new Error("알림 요청 실패");
        const payload = await response.json();
        if (active) {
          const items = Array.isArray(payload.notifications) ? payload.notifications : [];
          if (hasInitialSnapshot) {
            const newUnread = items.filter(item => !item.read && !knownIds.has(String(item.id)));
            if (newUnread.length) setNewAlert({
              title: newUnread.length === 1 ? newUnread[0].title : `새 매출 알림 ${newUnread.length}건`,
              detail: newUnread.length === 1 ? newUnread[0].detail : "알림 페이지에서 확인하세요.",
            });
          }
          knownIds = new Set(items.map(item => String(item.id)));
          hasInitialSnapshot = true;
          setNotifications(items);
          setUnreadCount(Number(payload.unreadCount || 0));
          setNotificationError("");
        }
      } catch {
        if (active) setNotificationError("알림을 불러오지 못했습니다. Spring Boot와 데이터베이스를 확인하세요.");
      } finally {
        pending = false;
        if (active && refreshAfterPending) { refreshAfterPending = false; void load(); }
      }
    };
    const scheduleNext = () => {
      const now = Date.now();
      const nextHalfMinute = (Math.floor(now / 30000) + 1) * 30000;
      timer = window.setTimeout(() => { void load(); scheduleNext(); }, nextHalfMinute - now + 500);
    };
    const onReturn = () => { if (!document.hidden) void load(); };
    void load();
    scheduleNext();
    window.addEventListener("focus", onReturn);
    document.addEventListener("visibilitychange", onReturn);
    return () => {
      active = false;
      window.clearTimeout(timer);
      window.removeEventListener("focus", onReturn);
      document.removeEventListener("visibilitychange", onReturn);
    };
  }, [isLoggedIn]);

  useEffect(() => {
    if (!newAlert) return undefined;
    const timer = window.setTimeout(() => setNewAlert(null), 8000);
    return () => window.clearTimeout(timer);
  }, [newAlert]);

  const updateRead = async (request) => {
    try {
      const response = await request();
      if (!response.ok) throw new Error("읽음 처리 실패");
      const payload = await response.json();
      setNotifications(Array.isArray(payload.notifications) ? payload.notifications : []);
      setUnreadCount(Number(payload.unreadCount || 0));
      setNotificationError("");
    } catch {
      setNotificationError("알림 읽음 상태를 저장하지 못했습니다.");
    }
  };

  const markRead = id => updateRead(() => cafeInsightApi.markNotificationRead(id));
  const markAllRead = () => updateRead(() => cafeInsightApi.markAllNotificationsRead());
  return { notifications, unreadCount, notificationError, newAlert, setNewAlert, markRead, markAllRead };
}
